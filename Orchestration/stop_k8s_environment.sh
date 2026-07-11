#!/bin/bash

# Enforce root/sudo privilege
if [ "$EUID" -ne 0 ]; then
  echo "Error: Please run this script with sudo:"
  echo "  sudo $0"
  exit 1
fi

CLUSTER_NAME="saga-cluster"
ORCHESTRATION_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_FILE="${ORCHESTRATION_DIR}/.port_forward_pids"

echo "=== Step 1: Stopping Port Forwarding ==="
if [ -f "${PID_FILE}" ]; then
    echo "Killing background port-forwarding processes..."
    while read -r pid; do
        if kill -0 "$pid" >/dev/null 2>&1; then
            kill "$pid"
            echo "  - Stopped process $pid"
        fi
    done < "${PID_FILE}"
    rm -f "${PID_FILE}"
    echo "All port-forwarding processes stopped."
else
    echo "No active port-forwarding PIDs found (.port_forward_pids not found)."
fi

# Clean up port-forward log files
echo "Cleaning up port-forward log files..."
rm -f "${ORCHESTRATION_DIR}/port-forward-"*.log

echo ""
echo "=== Step 2: Resource Cleanup Options ==="
echo "Microservices and Chaos Mesh are still running inside your Kubernetes cluster."
echo "Choose one of the options below to proceed:"
echo ""
echo "Option A (Keep Cluster): Do nothing. You can run './start_k8s_environment.sh' again to restart port-forwarding."
echo "Option B (Delete Cluster to free memory): Run the command below in WSL:"
echo "    kind delete cluster --name ${CLUSTER_NAME}"
echo "--------------------------------------------------------"
