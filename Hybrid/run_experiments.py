#!/usr/bin/env python3
import os
import sys
import time
import subprocess
import csv
import argparse
import requests
from io import StringIO
from openpyxl import Workbook
from openpyxl.styles import Font, Alignment, PatternFill, Border, Side
from openpyxl.utils import get_column_letter

# Resolve paths relative to the project root
SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, ".."))
os.chdir(PROJECT_ROOT)

# Define Queries
SAGA_QUERIES = {
    "Saga Completion Rate (%)": "clamp_max((sum(increase(saga_completed_total[1m])) / sum(increase(saga_started_total[1m])) * 100) or vector(100), 100)",
    "Compensation Success Rate (%)": "clamp_max((sum(increase(saga_compensation_success_total[1m])) / sum(increase(saga_compensation_attempted_total[1m])) * 100) or vector(100), 100)",
    "Saga Completed Count": "sum(increase(saga_completed_total[1m]))",
    "Saga Started Count": "sum(increase(saga_started_total[1m]))",
    "MTTC (s)": "rate(saga_mttc_timer_seconds_sum[1m]) / rate(saga_mttc_timer_seconds_count[1m])",
    "Zombie Saga Count": "saga_zombie_count"
}

INFRA_QUERIES = {
    "Order CPU (%)": "system_cpu_usage{application=\"order-service-hybrid\"} * 100",
    "Order Heap Memory (%)": "(sum(jvm_memory_used_bytes{application=\"order-service-hybrid\",area=\"heap\"}) / sum(jvm_memory_max_bytes{application=\"order-service-hybrid\",area=\"heap\"})) * 100",
    "Payment CPU (%)": "system_cpu_usage{application=\"payment-service-hybrid\"} * 100",
    "Payment Heap Memory (%)": "(sum(jvm_memory_used_bytes{application=\"payment-service-hybrid\",area=\"heap\"}) / sum(jvm_memory_max_bytes{application=\"payment-service-hybrid\",area=\"heap\"})) * 100",
    "Inventory CPU (%)": "system_cpu_usage{application=\"inventory-service-hybrid\"} * 100",
    "Inventory Heap Memory (%)": "(sum(jvm_memory_used_bytes{application=\"inventory-service-hybrid\",area=\"heap\"}) / sum(jvm_memory_max_bytes{application=\"inventory-service-hybrid\",area=\"heap\"})) * 100",
    "Temporal CPU (%)": "sum(rate(container_cpu_usage_seconds_total{container=\"temporal\"}[1m])) * 100"
}

MSG_QUERIES = {
    "Message Publish Rate (msg/s)": "sum(rate(kafka_topic_partition_current_offset{topic!~\".*-dlq\"}[1m])) or vector(0)",
    "Message Consume Rate (msg/s)": "sum(rate(kafka_consumergroup_current_offset[1m])) or vector(0)",
    "Kafka Consumer Lag": "sum(kafka_consumergroup_lag) or vector(0)",
    "Dead-Letter Queue (DLQ) Count": "sum(kafka_topic_partition_current_offset{topic=~\".*-dlq\"}) or vector(0)"
}

def log(msg):
    timestamp = time.strftime("%Y-%m-%d %H:%M:%S")
    formatted = f"[{timestamp}] {msg}"
    print(formatted)
    log_path = os.path.join(SCRIPT_DIR, "experiment_execution.log")
    with open(log_path, "a") as f:
        f.write(formatted + "\n")

def check_prerequisites():
    log("Checking prerequisites...")
    # Check Prometheus
    try:
        r = requests.get("http://localhost:9092/-/healthy", timeout=5)
        if r.status_code != 200:
            log("Error: Prometheus is not healthy on http://localhost:9092")
            sys.exit(1)
    except Exception as e:
        log(f"Error connecting to Prometheus: {e}")
        sys.exit(1)

    # Check Kubernetes Postgres
    cmd = ["sudo", "kubectl", "get", "pods", "-l", "app=postgres", "-o", "jsonpath={.items[0].status.phase}"]
    try:
        res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, check=True)
        if res.stdout.strip() != "Running":
            log("Error: Postgres pod is not running in Kubernetes")
            sys.exit(1)
    except Exception as e:
        log(f"Error checking Postgres pod: {e}")
        sys.exit(1)
    
    log("Prerequisites check passed successfully.")

def delete_chaos_workflows():
    log("Cleaning up active Chaos Mesh workflows...")
    cmd = ["sudo", "kubectl", "delete", "workflow", "--all", "-n", "default"]
    try:
        subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    except Exception as e:
        log(f"Warning during workflow cleanup: {e}")

def apply_chaos_workflow(yaml_path):
    log(f"Applying Chaos Mesh workflow: {yaml_path}")
    cmd = ["sudo", "kubectl", "apply", "-f", yaml_path]
    try:
        subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    except Exception as e:
        log(f"Error applying chaos workflow {yaml_path}: {e}")
        sys.exit(1)

def run_db_query(db_name, select_query):
    cmd = [
        "sudo", "kubectl", "exec", "-n", "default", "deployment/postgres", "--",
        "psql", "-U", "saga", "-d", db_name, "-c", f"COPY ({select_query}) TO STDOUT WITH CSV HEADER;"
    ]
    try:
        result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, check=True)
        f = StringIO(result.stdout)
        reader = csv.DictReader(f)
        return list(reader)
    except Exception as e:
        log(f"Error executing query in db {db_name}: {e}")
        return []

def perform_db_audit():
    log("Running Database Consistency Audit...")
    orders_raw = run_db_query("order_db_h", "SELECT id, status, customer_id FROM orders")
    payments_raw = run_db_query("payment_db_h", "SELECT order_id, status FROM payments")
    reservations_raw = run_db_query("inventory_db_h", "SELECT order_id, status FROM reservations")

    orders = {row['id']: row for row in orders_raw}
    payments = {row['order_id']: row for row in payments_raw}
    reservations = {row['order_id']: row for row in reservations_raw}

    total_orders = len(orders)
    consistent_completed = 0
    consistent_cancelled = 0
    inconsistent_count = 0
    unresolved_count = 0
    details = []

    for order_id, order in orders.items():
        order_status = order['status']
        payment = payments.get(order_id)
        payment_status = payment['status'] if payment else "MISSING"
        reservation = reservations.get(order_id)
        res_status = reservation['status'] if reservation else "MISSING"

        if order_status == 'COMPLETED':
            if payment_status == 'COMPLETED' and res_status == 'RESERVED':
                consistent_completed += 1
            else:
                inconsistent_count += 1
                details.append((
                    order_id,
                    order['customer_id'],
                    order_status,
                    payment_status,
                    res_status,
                    "Completed order but payment not Completed or inventory not Reserved"
                ))
        elif order_status == 'CANCELLED':
            p_ok = payment_status in ["FAILED", "REFUNDED", "MISSING"]
            r_ok = res_status in ["RELEASED", "CANCELLED", "MISSING"]
            if p_ok and r_ok:
                consistent_cancelled += 1
            else:
                inconsistent_count += 1
                details.append((
                    order_id,
                    order['customer_id'],
                    order_status,
                    payment_status,
                    res_status,
                    "Cancelled order but payment is Completed or inventory is Reserved"
                ))
        elif order_status in ['PENDING', 'PAYMENT_PROCESSING', 'PAYMENT_PROCESSED', 'INVENTORY_RESERVING', 'INVENTORY_RESERVED']:
            unresolved_count += 1
            details.append((
                order_id,
                order['customer_id'],
                order_status,
                payment_status,
                res_status,
                "Saga stuck in transient/unresolved state"
            ))

    summary = {
        "Audit Timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
        "Total Orders": total_orders,
        "Consistent Completed": consistent_completed,
        "Consistent Cancelled": consistent_cancelled,
        "Inconsistent Sagas (Zombie)": inconsistent_count,
        "Unresolved/Transient Sagas": unresolved_count
    }
    
    log(f"DB Audit Summary: Total={total_orders}, Completed={consistent_completed}, Cancelled={consistent_cancelled}, Inconsistent={inconsistent_count}, Unresolved={unresolved_count}")
    return summary, details

def query_prometheus_range(query, start, end, step=10):
    url = "http://localhost:9092/api/v1/query_range"
    params = {
        "query": query,
        "start": str(start),
        "end": str(end),
        "step": f"{step}s"
    }
    try:
        response = requests.get(url, params=params, timeout=15)
        if response.status_code == 200:
            res_json = response.json()
            if res_json.get("status") == "success":
                result = res_json.get("data", {}).get("result", [])
                if result:
                    values = result[0].get("values", [])
                    return {int(float(t)): float(v) for t, v in values}
    except Exception as e:
        log(f"Warning: Prometheus query failed for '{query}': {e}")
    return {}

def align_metrics(queries, start_time, end_time, step):
    import math
    timestamps = list(range(int(start_time), int(end_time) + 1, step))
    raw_data = {name: query_prometheus_range(q, start_time, end_time, step) for name, q in queries.items()}
    
    # Metrics that should remain blank (None) when no data is available instead of defaulting to 0
    BLANK_WHEN_MISSING = {"MTTC (s)"}

    aligned_rows = []
    for target_t in timestamps:
        abs_time = time.strftime('%Y-%m-%d %H:%M:%S', time.localtime(target_t))
        row = {
            "Timestamp": target_t - int(start_time), # relative time in seconds
            "Absolute Time": abs_time
        }
        for name, data in raw_data.items():
            best_t = None
            min_diff = step / 2 + 1
            for t in data.keys():
                diff = abs(t - target_t)
                if diff < min_diff:
                    min_diff = diff
                    best_t = t
            
            if best_t is None:
                if name in {"Saga Completion Rate (%)", "Compensation Success Rate (%)"}:
                    row[name] = 100.0
                else:
                    row[name] = None if name in BLANK_WHEN_MISSING else 0.0
            else:
                val = data[best_t]
                if math.isnan(val) or math.isinf(val):
                    if name in {"Saga Completion Rate (%)", "Compensation Success Rate (%)"}:
                        row[name] = 100.0
                    else:
                        row[name] = None if name in BLANK_WHEN_MISSING else 0.0
                else:
                    row[name] = val
        aligned_rows.append(row)
    return aligned_rows

def write_sheet_data(ws, headers, rows):
    # Header styling
    ws.append(headers)
    ws.row_dimensions[1].height = 24
    header_fill = PatternFill(start_color="1F497D", end_color="1F497D", fill_type="solid")
    header_font = Font(name="Calibri", size=11, bold=True, color="FFFFFF")
    thin_border = Border(
        left=Side(style='thin', color='D3D3D3'),
        right=Side(style='thin', color='D3D3D3'),
        top=Side(style='thin', color='D3D3D3'),
        bottom=Side(style='thin', color='D3D3D3')
    )
    for col_idx in range(1, len(headers) + 1):
        cell = ws.cell(row=1, column=col_idx)
        cell.fill = header_fill
        cell.font = header_font
        cell.alignment = Alignment(horizontal="center", vertical="center")
        cell.border = thin_border

    # Data row styling
    for r_idx, row in enumerate(rows, start=2):
        ws.row_dimensions[r_idx].height = 20
        for c_idx, val in enumerate(row, start=1):
            cell = ws.cell(row=r_idx, column=c_idx, value=val)
            cell.font = Font(name="Calibri", size=10)
            cell.alignment = Alignment(horizontal="left", vertical="center")
            cell.border = thin_border
            if isinstance(val, float):
                cell.number_format = '0.00'
            elif isinstance(val, int):
                cell.number_format = '#,##0'

    # Auto column widths
    for col_idx, col in enumerate(ws.columns, start=1):
        max_len = max(len(str(cell.value or '')) for cell in col)
        col_letter = get_column_letter(col_idx)
        ws.column_dimensions[col_letter].width = max(max_len + 3, 12)

def save_to_excel(filename, start_time, end_time, db_summary, db_details, step=10):
    log(f"Exporting metrics to Excel: {filename}")
    wb = Workbook()
    
    # 1. Saga Metrics Sheet
    ws_saga = wb.active
    ws_saga.title = "Saga Metrics"
    saga_data = align_metrics(SAGA_QUERIES, start_time, end_time, step)
    saga_headers = ["Relative Time (s)", "Absolute Time"] + list(SAGA_QUERIES.keys())
    saga_rows = [[r["Timestamp"], r["Absolute Time"]] + [r[q] for q in SAGA_QUERIES.keys()] for r in saga_data]
    write_sheet_data(ws_saga, saga_headers, saga_rows)

    # 2. Infrastructure Metrics Sheet
    ws_infra = wb.create_sheet("Infrastructure Metrics")
    infra_data = align_metrics(INFRA_QUERIES, start_time, end_time, step)
    infra_headers = ["Relative Time (s)", "Absolute Time"] + list(INFRA_QUERIES.keys())
    infra_rows = [[r["Timestamp"], r["Absolute Time"]] + [r[q] for q in INFRA_QUERIES.keys()] for r in infra_data]
    write_sheet_data(ws_infra, infra_headers, infra_rows)

    # 3. Messaging Metrics Sheet
    ws_msg = wb.create_sheet("Messaging Metrics")
    msg_data = align_metrics(MSG_QUERIES, start_time, end_time, step)
    msg_headers = ["Relative Time (s)", "Absolute Time"] + list(MSG_QUERIES.keys())
    msg_rows = [[r["Timestamp"], r["Absolute Time"]] + [r[q] for q in MSG_QUERIES.keys()] for r in msg_data]
    write_sheet_data(ws_msg, msg_headers, msg_rows)

    # 4. Database Audit Sheet
    ws_db = wb.create_sheet("Database Audit")
    # Write summary
    ws_db.row_dimensions[1].height = 24
    ws_db.merge_cells("A1:B1")
    ws_db["A1"] = "DATABASE INTEGRITY SUMMARY"
    ws_db["A1"].font = Font(name="Calibri", size=11, bold=True, color="FFFFFF")
    ws_db["A1"].fill = PatternFill(start_color="366092", end_color="366092", fill_type="solid")
    ws_db["A1"].alignment = Alignment(horizontal="center", vertical="center")
    
    border_side = Side(style='thin', color='D3D3D3')
    thin_border = Border(left=border_side, right=border_side, top=border_side, bottom=border_side)
    
    r_idx = 2
    for k, v in db_summary.items():
        ws_db.row_dimensions[r_idx].height = 20
        cell_a = ws_db.cell(row=r_idx, column=1, value=k)
        cell_b = ws_db.cell(row=r_idx, column=2, value=v)
        cell_a.font = Font(name="Calibri", size=10, bold=True)
        cell_b.font = Font(name="Calibri", size=10)
        cell_a.border = thin_border
        cell_b.border = thin_border
        if isinstance(v, int):
            cell_b.number_format = '#,##0'
        r_idx += 1
        
    # Spacer
    r_idx += 1
    
    # Write detailed inconsistencies
    ws_db.merge_cells(start_row=r_idx, start_column=1, end_row=r_idx, end_column=6)
    ws_db.cell(row=r_idx, column=1, value="INCONSISTENT / UNRESOLVED SAGA DETAILS").font = Font(name="Calibri", size=11, bold=True, color="FFFFFF")
    ws_db.cell(row=r_idx, column=1).fill = PatternFill(start_color="C00000", end_color="C00000", fill_type="solid")
    ws_db.cell(row=r_idx, column=1).alignment = Alignment(horizontal="center", vertical="center")
    ws_db.row_dimensions[r_idx].height = 24
    r_idx += 1

    db_headers = ["Order ID", "Customer ID", "Order Status", "Payment Status", "Reservation Status", "Audit Issue / Description"]
    ws_db.row_dimensions[r_idx].height = 24
    for c_idx, h in enumerate(db_headers, start=1):
        cell = ws_db.cell(row=r_idx, column=c_idx, value=h)
        cell.font = Font(name="Calibri", size=10, bold=True, color="FFFFFF")
        cell.fill = PatternFill(start_color="595959", end_color="595959", fill_type="solid")
        cell.alignment = Alignment(horizontal="center", vertical="center")
        cell.border = thin_border
    r_idx += 1

    for row_val in db_details:
        ws_db.row_dimensions[r_idx].height = 20
        for c_idx, val in enumerate(row_val, start=1):
            cell = ws_db.cell(row=r_idx, column=c_idx, value=val)
            cell.font = Font(name="Calibri", size=10)
            cell.border = thin_border
        r_idx += 1
        
    # Set widths for DB sheet
    for col_idx, col in enumerate(ws_db.columns, start=1):
        max_len = max(len(str(cell.value or '')) for cell in col)
        col_letter = get_column_letter(col_idx)
        ws_db.column_dimensions[col_letter].width = max(max_len + 3, 14)
        
    wb.save(filename)
    log(f"Successfully saved {filename}")

def execute_db_statement(db_name, sql_statement):
    cmd = [
        "sudo", "kubectl", "exec", "-n", "default", "deployment/postgres", "--",
        "psql", "-U", "saga", "-d", db_name, "-c", sql_statement
    ]
    try:
        subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, check=True)
    except Exception as e:
        log(f"Error executing statement in db {db_name}: {e}")

def clean_database_tables():
    log("Truncating transaction tables (orders, order_items, payments, reservations, saga_instances, saga_executions)...")
    execute_db_statement("order_db_h", "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND datname = 'order_db_h'; DO $$ BEGIN IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'orders') THEN TRUNCATE TABLE orders, order_items CASCADE; END IF; IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'saga_instances') THEN TRUNCATE TABLE saga_instances CASCADE; END IF; IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'saga_executions') THEN TRUNCATE TABLE saga_executions CASCADE; END IF; END $$;")
    execute_db_statement("payment_db_h", "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND datname = 'payment_db_h'; DO $$ BEGIN IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'payments') THEN TRUNCATE TABLE payments CASCADE; END IF; END $$;")
    execute_db_statement("inventory_db_h", "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND datname = 'inventory_db_h'; DO $$ BEGIN IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'reservations') THEN TRUNCATE TABLE reservations CASCADE; END IF; END $$;")
    log("Setting default inventory quantity...")
    execute_db_statement("inventory_db_h", "DO $$ BEGIN IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'inventory_items') THEN UPDATE inventory_items SET available_quantity = 99999999; END IF; END $$;")
    log("Transaction tables truncated and inventory reset successfully.")

def restart_prometheus():
    log("Restarting Prometheus deployment to clear dashboard data...")
    try:
        subprocess.run(["sudo", "kubectl", "rollout", "restart", "deployment/prometheus"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/prometheus"], check=True)
        log("Waiting 15 seconds for self-healing port-forwarding to reconnect...")
        time.sleep(15)
    except Exception as e:
        log(f"Error restarting Prometheus: {e}")

def restart_microservices():
    log("Scaling down microservices to 0 replicas to release database locks...")
    try:
        subprocess.run(["sudo", "kubectl", "scale", "deployment/order-service", "deployment/payment-service", "deployment/inventory-service", "deployment/saga-orchestrator", "--replicas=0"], check=True)
        # Restart postgres, kafka, postgres-temporal, and temporal to clear any remaining connections/messages/workflows
        subprocess.run(["sudo", "kubectl", "rollout", "restart", "deployment/postgres", "deployment/kafka", "deployment/postgres-temporal", "deployment/temporal"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/postgres"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/kafka"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/postgres-temporal"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/temporal"], check=True)
        log("Waiting 60 seconds for systems to fully initialize...")
        time.sleep(60)
    except Exception as e:
        log(f"Error scaling down microservices / restarting postgres & kafka: {e}")

def prepare_jmx(jmx_path, duration=None):
    temp_jmx = jmx_path.replace(".jmx", "_temp.jmx")
    try:
        with open(jmx_path, "r", encoding="utf-8") as f:
            content = f.read()
        
        # 1. Update the HTTP Server port to 8101 for Hybrid
        content = content.replace('<stringProp name="HTTPSampler.port">8081</stringProp>', 
                                  '<stringProp name="HTTPSampler.port">8101</stringProp>')
        content = content.replace('<stringProp name="HTTPSampler.port">8091</stringProp>', 
                                  '<stringProp name="HTTPSampler.port">8101</stringProp>')
        
        # 2. Update duration if specified
        if duration:
            import re
            content = re.sub(
                r'<longProp name="ThreadGroup\.duration">\d+</longProp>',
                f'<longProp name="ThreadGroup.duration">{duration}</longProp>',
                content
            )
            
        with open(temp_jmx, "w", encoding="utf-8") as f:
            f.write(content)
        return temp_jmx
    except Exception as e:
        log(f"Error preparing JMX file: {e}")
        return jmx_path

def prepare_jmx_warmup(jmx_path, warmup_duration=60, warmup_threads=5):
    """Prepare a lightweight warmup JMX with reduced threads and short duration.
    Used to prime JVM, HikariCP pools, gRPC channels, and Kafka consumer groups
    before the actual benchmark run starts."""
    import re
    warmup_jmx = jmx_path.replace(".jmx", "_warmup.jmx")
    try:
        with open(jmx_path, "r", encoding="utf-8") as f:
            content = f.read()
        # Fix port
        content = content.replace('<stringProp name="HTTPSampler.port">8081</stringProp>',
                                  '<stringProp name="HTTPSampler.port">8101</stringProp>')
        content = content.replace('<stringProp name="HTTPSampler.port">8091</stringProp>',
                                  '<stringProp name="HTTPSampler.port">8101</stringProp>')
        # Override duration
        content = re.sub(
            r'<longProp name="ThreadGroup\.duration">\d+</longProp>',
            f'<longProp name="ThreadGroup.duration">{warmup_duration}</longProp>',
            content
        )
        # Override thread count
        content = re.sub(
            r'<intProp name="ThreadGroup\.num_threads">\d+</intProp>',
            f'<intProp name="ThreadGroup.num_threads">{warmup_threads}</intProp>',
            content
        )
        # Override ramp time to 10 seconds for warmup
        content = re.sub(
            r'<intProp name="ThreadGroup\.ramp_time">\d+</intProp>',
            '<intProp name="ThreadGroup.ramp_time">10</intProp>',
            content
        )
        with open(warmup_jmx, "w", encoding="utf-8") as f:
            f.write(content)
        return warmup_jmx
    except Exception as e:
        log(f"Error preparing warmup JMX file: {e}")
        return None

def run_warmup_phase(jmx_file, warmup_duration=60, warmup_threads=5):
    """Execute a short warmup load to prime JVMs, HikariCP pools, gRPC channels,
    and Kafka consumer groups before the actual benchmark."""
    log(f"--- WARMUP PHASE START ({warmup_threads} threads, {warmup_duration}s) ---")
    log("Running warmup load to prime JVM, connection pools, and Kafka consumers...")
    warmup_jmx = prepare_jmx_warmup(jmx_file, warmup_duration, warmup_threads)
    if not warmup_jmx:
        log("Warning: Could not create warmup JMX, skipping warmup phase.")
        return
    try:
        warmup_jtl = "runs/Hybrid/warmup_raw.jtl"
        if os.path.exists(warmup_jtl):
            os.remove(warmup_jtl)
        cmd = [
            "/mnt/c/Windows/System32/cmd.exe", "/c",
            rf"E:\apache-jmeter-5.6.3\bin\jmeter.bat -n -t {warmup_jmx} -l {warmup_jtl.replace('/', chr(92))}"
        ]
        log(f"Launching JMeter warmup process...")
        warmup_proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        warmup_proc.wait()
        log("Warmup JMeter process finished. Waiting 30 seconds for in-flight sagas to settle...")
        time.sleep(30)
    except Exception as e:
        log(f"Warning: warmup phase encountered an error: {e}")
    finally:
        # Always clean up warmup JMX file
        if warmup_jmx and os.path.exists(warmup_jmx):
            try:
                os.remove(warmup_jmx)
            except Exception:
                pass
    log("--- WARMUP PHASE COMPLETE ---")


def execute_run(exp_name, trial, jmx_file, chaos_yaml, dry_run=False, duration=None):
    log(f"============================================================")
    log(f"STARTING: {exp_name} | Trial {trial}")
    log(f"============================================================")

    # 1. Setup outputs
    os.makedirs("runs/Hybrid", exist_ok=True)
    raw_jtl = f"runs\\Hybrid\\{exp_name}_run{trial}_raw.jtl"
    excel_out = f"runs/Hybrid/{exp_name}_run{trial}.xlsx"

    if os.path.exists(excel_out):
        log(f"Existing Excel file found: {excel_out}. Deleting...")
        try:
            os.remove(excel_out)
        except Exception as e:
            log(f"Warning: could not delete existing Excel file {excel_out}: {e}")

    raw_jtl_wsl = raw_jtl.replace("\\", "/")
    if os.path.exists(raw_jtl_wsl):
        log(f"Existing Raw JTL file found: {raw_jtl_wsl}. Deleting...")
        try:
            os.remove(raw_jtl_wsl)
        except Exception as e:
            log(f"Warning: could not delete existing Raw JTL file {raw_jtl_wsl}: {e}")

    # 2. Cleanup Workflows, Restart Services to free locks, Truncate DB, Restart Prometheus
    delete_chaos_workflows()
    restart_microservices()
    clean_database_tables()
    
    log("Scaling microservices back up to 1 replica...")
    try:
        subprocess.run(["sudo", "kubectl", "scale", "deployment/order-service", "deployment/payment-service", "deployment/inventory-service", "deployment/saga-orchestrator", "--replicas=1"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/order-service"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/payment-service"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/inventory-service"], check=True)
        subprocess.run(["sudo", "kubectl", "rollout", "status", "deployment/saga-orchestrator"], check=True)
        
        log("Waiting for database tables to be initialized and seeded by microservices...")
        for i in range(30):
            result = run_db_query("inventory_db_h", "SELECT count(*) FROM inventory_items")
            if result and int(result[0].get('count', 0)) > 0:
                log("Database tables initialized and seeded successfully.")
                break
            time.sleep(2)
            
        log("Setting default inventory quantity (post-initialization)...")
        execute_db_statement("inventory_db_h", "UPDATE inventory_items SET available_quantity = 99999999;")
        log("Waiting 15 seconds for self-healing port-forwarding to reconnect...")
        time.sleep(15)
    except Exception as e:
        log(f"Error scaling up microservices: {e}")
        
    # 2b. Run warmup load to prime JVMs, HikariCP pools, gRPC channels, and Kafka consumers.
    #     This avoids cold-start latency spike corrupting benchmark metrics.
    if not dry_run:
        run_warmup_phase(jmx_file, warmup_duration=60, warmup_threads=5)
        # Clean up warmup DB records so they don't pollute the DB audit counts.
        log("Flushing warmup DB records (orders, payments, reservations)...")
        clean_database_tables()
        execute_db_statement("inventory_db_h", "UPDATE inventory_items SET available_quantity = 99999999;")

    restart_prometheus()
    
    # 3. Get start time
    start_time = int(time.time())
    
    # Always prepare the JMX file to ensure ports are correctly set to 8101 for Hybrid
    actual_jmx = prepare_jmx(jmx_file, duration)

    if dry_run:
        log("[DRY-RUN] Executing mock jmeter load (10 seconds)...")
        # Run a short curl to generate a single order
        subprocess.run([
            "curl", "-s", "-X", "POST", "http://localhost:8101/api/orders",
            "-H", "Content-Type: application/json",
            "-d", '{"customerId": "CUST-DRYRUN", "items": [{"productId": "product-004", "productName": "AirPods Pro", "quantity": 1, "price": 249.99}]}'
        ], stdout=subprocess.DEVNULL)
        
        if chaos_yaml:
            apply_chaos_workflow(chaos_yaml)
            time.sleep(5)
            delete_chaos_workflows()
            time.sleep(5)
        else:
            time.sleep(10)
    else:
        if exp_name == "exp4":
            log("Waiting 60 seconds for microservices to fully start/stabilize before launching JMeter...")
            time.sleep(120)

        # Launch JMeter via cmd.exe in background
        cmd = [
            "/mnt/c/Windows/System32/cmd.exe", "/c",
            rf"E:\apache-jmeter-5.6.3\bin\jmeter.bat -n -t {actual_jmx} -l {raw_jtl}"
        ]
        log(f"Launching JMeter process: {' '.join(cmd)}")
        jmeter_proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        
        # Wait 5 seconds to ensure JMeter has started
        time.sleep(5)
        
        if chaos_yaml:
            apply_chaos_workflow(chaos_yaml)

        # Wait for JMeter process to complete
        log("Monitoring JMeter test run. Waiting for process completion...")
        jmeter_proc.wait()
        log("JMeter process finished.")
        
        log("Starting 3-minute (180s) draining phase to allow in-flight sagas to complete...")
        time.sleep(180)
        log("Draining phase completed.")

    # 4. Get end time
    end_time = int(time.time())
    
    # Clean up workflows and temporary JMX files
    delete_chaos_workflows()
    if actual_jmx != jmx_file and os.path.exists(actual_jmx):
        try:
            os.remove(actual_jmx)
        except Exception as e:
            log(f"Warning: could not delete temporary JMX file {actual_jmx}: {e}")

    # 5. DB consistency audit
    db_summary, db_details = perform_db_audit()

    # 6. Gather and write metrics to Excel
    save_to_excel(excel_out, start_time, end_time, db_summary, db_details, step=5 if dry_run else 10)
    log(f"FINISHED: {exp_name} | Trial {trial}")

def main():
    # Clean execution log before starting the run
    log_path = os.path.join(SCRIPT_DIR, "experiment_execution.log")
    try:
        with open(log_path, "w") as f:
            pass
    except Exception as e:
        print(f"Warning: could not clear log file: {e}")

    parser = argparse.ArgumentParser(description="Chaos Testing Automated Execution Suite")
    parser.add_argument("--dry-run", action="store_true", help="Runs a quick mock trial (10 seconds) of each experiment to verify system integration")
    parser.add_argument("--experiment", "-e", choices=["baseline", "exp1", "exp2", "exp3", "exp4"], help="Execute only a specific experiment (baseline, exp1, exp2, exp3, exp4)")
    parser.add_argument("--runs", "-r", type=int, default=3, help="Number of runs/trials to execute for each experiment (default: 3)")
    parser.add_argument("--duration", "-t", type=int, help="JMeter test duration per run in seconds (default: JMX file default, 900)")
    args = parser.parse_args()

    check_prerequisites()

    all_experiments = [
        ("baseline", "jmeter_hybrid.jmx", None),
        ("exp1", "jmeter_hybrid.jmx", "chaos-mesh/exp-01-pod-failure.yaml"),
        ("exp2", "jmeter_hybrid.jmx", "chaos-mesh/exp-02-network-latency_temporal.yaml"),
        ("exp3", "jmeter_hybrid.jmx", "chaos-mesh/exp-03-network-partition_temporal.yaml"),
        ("exp4", "jmeter_hybrid.jmx", "chaos-mesh/exp-04-resource-exhaustion.yaml")
    ]

    if args.experiment:
        experiments = [e for e in all_experiments if e[0] == args.experiment]
        log(f"Filtering suite to run only: {args.experiment}")
    else:
        experiments = all_experiments

    log(f"Starting test suite. Total experiments to run: {len(experiments)} ({args.runs} runs each, total {len(experiments)*args.runs} runs). Dry run: {args.dry_run}")

    for exp_name, jmx_file, chaos_yaml in experiments:
        # Clean up all existing Excel files for this experiment across all trials
        import glob
        existing_pattern = os.path.join("runs", "Hybrid", f"{exp_name}_run*.xlsx")
        for f in glob.glob(existing_pattern):
            log(f"Cleaning old experiment Excel file: {f}")
            try:
                os.remove(f)
            except Exception as e:
                log(f"Warning: could not delete {f}: {e}")

        for trial in range(1, args.runs + 1):
            execute_run(exp_name, trial, jmx_file, chaos_yaml, dry_run=args.dry_run, duration=args.duration)

    log("============================================================")
    log("ALL EXPERIMENTS COMPLETED SUCCESSFULLY!")
    log("============================================================")

if __name__ == "__main__":
    main()
