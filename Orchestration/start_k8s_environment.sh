#!/bin/bash

# Exit immediately if a command exits with a non-zero status
set -e

# Enforce root/sudo privilege
if [ "$EUID" -ne 0 ]; then
  echo "Error: Please run this script with sudo:"
  echo "  sudo $0"
  exit 1
fi

CLUSTER_NAME="saga-cluster"
ORCHESTRATION_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_FILE="${ORCHESTRATION_DIR}/.port_forward_pids"

echo "=== Step 1: Checking Kind Cluster status ==="
if kind get clusters | grep -q "^${CLUSTER_NAME}$"; then
    echo "Kind cluster '${CLUSTER_NAME}' already exists."
else
    echo "Creating Kind cluster '${CLUSTER_NAME}'..."
    kind create cluster --name "${CLUSTER_NAME}"
fi

echo "=== Building microservice Docker images ==="
echo "Building orchestration-order-service..."
docker build -t orchestration-order-service:latest "${ORCHESTRATION_DIR}/order-service"

echo "Building orchestration-payment-service..."
docker build -t orchestration-payment-service:latest "${ORCHESTRATION_DIR}/payment-service"

echo "Building orchestration-inventory-service..."
docker build -t orchestration-inventory-service:latest "${ORCHESTRATION_DIR}/inventory-service"

echo "Loading local microservice images into Kind..."
kind load docker-image orchestration-order-service:latest --name "${CLUSTER_NAME}"
kind load docker-image orchestration-payment-service:latest --name "${CLUSTER_NAME}"
kind load docker-image orchestration-inventory-service:latest --name "${CLUSTER_NAME}"

echo "=== Step 2: Deploying Microservices Stack ==="
cd "${ORCHESTRATION_DIR}"
echo "Applying Kubernetes deployments from k8s-orchestration-deployment.yaml..."
kubectl apply -f k8s-orchestration-deployment.yaml

echo "=== Step 3: Checking Chaos Mesh Installation ==="
if kubectl get ns chaos-mesh >/dev/null 2>&1; then
    echo "Namespace 'chaos-mesh' already exists."
else
    echo "Installing Chaos Mesh..."
    helm repo add chaos-mesh https://charts.chaos-mesh.org
    helm repo update
    kubectl create ns chaos-mesh
    helm install chaos-mesh chaos-mesh/chaos-mesh -n chaos-mesh \
        --set chaosDaemon.runtime=containerd \
        --set chaosDaemon.socketPath=/run/containerd/containerd.sock
fi

echo "=== Step 4: Waiting for all pods to be READY ==="
echo "Waiting for core services pods (this may take a minute)..."
kubectl wait --namespace default --for=condition=ready pod --all --timeout=180s || {
    echo "Warning: Some default namespace pods are taking longer to be ready. Showing status:"
    kubectl get pods -n default
}

echo "Waiting for Chaos Mesh pods..."
kubectl wait --namespace chaos-mesh --for=condition=ready pod --all --timeout=180s || {
    echo "Warning: Some chaos-mesh pods are taking longer to be ready. Showing status:"
    kubectl get pods -n chaos-mesh
}

echo "=== Step 5: Setting up Port Forwarding ==="
# Kill any existing port-forwards first to avoid bind errors
if [ -f "${PID_FILE}" ]; then
    echo "Cleaning up previous port-forwarding processes..."
    while read -r pid; do
        kill "$pid" >/dev/null 2>&1 || true
    done < "${PID_FILE}"
    rm -f "${PID_FILE}"
fi

# Clean up any lingering kubectl port-forward processes directly to ensure no bind conflicts
pkill -f "kubectl port-forward" || true

# Function to perform self-healing port forwarding
# Arguments: service_name, port_mapping, log_name, label_selector, namespace
self_heal_port_forward() {
    local svc_name="$1"
    local port_map="$2"
    local log_name="$3"
    local selector="$4"
    local ns="$5"
    
    local local_port="${port_map%%:*}"
    local log_file="${ORCHESTRATION_DIR}/port-forward-${log_name}.log"
    
    # Determine health check URL
    local health_url=""
    case "$log_name" in
        order|payment|inventory) health_url="http://127.0.0.1:${local_port}/actuator/health" ;;
        prometheus) health_url="http://127.0.0.1:${local_port}/-/healthy" ;;
        grafana) health_url="http://127.0.0.1:${local_port}/api/health" ;;
        chaos|temporal) health_url="http://127.0.0.1:${local_port}/" ;;
    esac
    
    # We run the loop in a background subshell
    (
        set +e
        local pf_pid=""
        trap 'if [ -n "$pf_pid" ]; then kill "$pf_pid" 2>/dev/null || true; fi; exit' INT TERM EXIT
        
        while true; do
            # Resolve active running pod name
            local pod_name=""
            pod_name=$(kubectl get pods -n "$ns" -l "$selector" --field-selector=status.phase=Running -o jsonpath='{.items[0].metadata.name}' 2>/dev/null)
            
            if [ -n "$pod_name" ]; then
                echo "[$(date '+%Y-%m-%d %H:%M:%S')] Active pod found: ${pod_name}. Launching kubectl port-forward..." >> "$log_file"
                
                # Launch port-forward targeting the specific pod
                kubectl port-forward -n "$ns" "pod/${pod_name}" "$port_map" --address 0.0.0.0 >> "$log_file" 2>&1 &
                pf_pid=$!
                
                local fail_count=0
                # Monitor the port-forward process and the active pod
                while true; do
                    sleep 2
                    
                    # If the port-forward process died, break to restart it
                    if ! kill -0 "$pf_pid" 2>/dev/null; then
                        echo "[$(date '+%Y-%m-%d %H:%M:%S')] kubectl port-forward process died." >> "$log_file"
                        pf_pid=""
                        break
                    fi
                    
                    # Check if the active running pod has changed
                    local current_pod=""
                    current_pod=$(kubectl get pods -n "$ns" -l "$selector" --field-selector=status.phase=Running -o jsonpath='{.items[0].metadata.name}' 2>/dev/null)
                    
                    if [ "$current_pod" != "$pod_name" ] && [ -n "$current_pod" ]; then
                        echo "[$(date '+%Y-%m-%d %H:%M:%S')] Active pod changed from ${pod_name} to ${current_pod}. Reconnecting..." >> "$log_file"
                        kill "$pf_pid" 2>/dev/null || true
                        pf_pid=""
                        break
                    fi
                    
                    # Perform health check if health URL is defined
                    if [ -n "$health_url" ]; then
                        # Curl the health URL with a 1s timeout
                        if curl -s -f --connect-timeout 1 --max-time 2 "$health_url" >/dev/null; then
                            fail_count=0
                        else
                            # Only count failure if the pod is still running (to avoid false positives during normal recreation)
                            if [ "$current_pod" = "$pod_name" ]; then
                                fail_count=$((fail_count + 1))
                                echo "[$(date '+%Y-%m-%d %H:%M:%S')] Health check failed ($fail_count/15) for ${svc_name} at ${health_url}" >> "$log_file"
                                if [ "$fail_count" -ge 15 ]; then
                                    echo "[$(date '+%Y-%m-%d %H:%M:%S')] Port-forward for ${svc_name} is unhealthy after 30s of failures. Restarting..." >> "$log_file"
                                    kill "$pf_pid" 2>/dev/null || true
                                    pf_pid=""
                                    break
                                fi
                            else
                                fail_count=0
                            fi
                        fi
                    fi
                done
            else
                echo "[$(date '+%Y-%m-%d %H:%M:%S')] No running pod found for ${svc_name} matching ${selector}. Retrying in 2s..." >> "$log_file"
                sleep 2
            fi
        done
    ) >/dev/null 2>&1 &
    local main_pid=$!
    echo "$main_pid" >> "${PID_FILE}"
}

# Define services to map: "service_name port:targetPort log_name"
SERVICES=(
    "order-service 8091:8091 order"
    "payment-service 8092:8092 payment"
    "inventory-service 8093:8093 inventory"
    "postgres 5433:5432 postgres"
    "prometheus 9091:9090 prometheus"
    "grafana 33001:3000 grafana"
    "temporal-web 8080:8080 temporal"
)

echo "Starting self-healing port-forwarding for microservices..."
for svc in "${SERVICES[@]}"; do
    read -r name port logname <<< "$svc"
    self_heal_port_forward "$name" "$port" "$logname" "app=$name" "default"
    echo "  - $name forwarded to http://localhost:${port%%:*}"
done

echo "Starting self-healing port-forwarding for Chaos Mesh Dashboard..."
self_heal_port_forward "chaos-dashboard" "2333:2333" "chaos" "app.kubernetes.io/component=chaos-dashboard" "chaos-mesh"
echo "  - Chaos Mesh Dashboard forwarded to http://localhost:2333"

echo "=== Step 6: Generating Chaos Mesh Access Token ==="
echo "Generating login token for chaos-admin account..."
TOKEN=$(kubectl create token chaos-admin -n chaos-mesh 2>/dev/null || echo "Run: 'sudo kubectl create token chaos-admin -n chaos-mesh' to generate token manually")
echo "----------------------------------------------------------------"
echo "Chaos Mesh Login Token:"
echo "$TOKEN"
echo "----------------------------------------------------------------"

# Set ownership of created files to original user if running under sudo
if [ -n "$SUDO_USER" ]; then
    chown "$SUDO_USER:$SUDO_USER" "${PID_FILE}" "${ORCHESTRATION_DIR}/port-forward-"*.log || true
fi

echo "Setup completed successfully!"
