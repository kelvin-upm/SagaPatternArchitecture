#!/usr/bin/env python3
"""
Generate average Excel reports for the Choreography stack experiments.
Reads all 3 trial xlsx files per experiment and produces:
  1. {exp}_average.xlsx  — per-experiment averaged workbook (matching Hybrid/Orchestration format)
  2. choreography_full_average.xlsx — combined summary across all 5 experiments
"""

import os
import openpyxl
from openpyxl import Workbook
from openpyxl.styles import Font, Alignment, PatternFill, Border, Side
from openpyxl.utils import get_column_letter

RUNS_DIR = "/mnt/e/workspace/Project Proposal/runs/Choreography"

EXPERIMENTS = [
    ("baseline", "Baseline (No Chaos)"),
    ("exp1",     "Exp1: Pod Failure"),
    ("exp2",     "Exp2: Network Latency"),
    ("exp3",     "Exp3: Network Partition"),
    ("exp4",     "Exp4: Resource Exhaustion"),
]

MTTR_MAP = {
    "baseline": "N/A (No Chaos)",
    "exp1":     "Auto-recovered via Kafka consumer retry",
    "exp2":     "Sagas queued; recovered after chaos window",
    "exp3":     "Sagas queued; recovered after chaos window",
    "exp4":     "Gradual slowdown; recovered after chaos window",
}

# Styling helpers
HEADER_BLUE  = "366092"
HEADER_DARK  = "595959"
HEADER_RED   = "C00000"
SUMMARY_BLUE = "1F3864"
ALT_ROW      = "EBF3FB"
WHITE        = "FFFFFF"
LIGHT_GRAY   = "F2F2F2"

def thin_border():
    s = Side(style='thin', color='D3D3D3')
    return Border(left=s, right=s, top=s, bottom=s)

def style_header_cell(cell, bg=HEADER_BLUE):
    cell.font = Font(name="Calibri", size=10, bold=True, color=WHITE)
    cell.fill = PatternFill(start_color=bg, end_color=bg, fill_type="solid")
    cell.alignment = Alignment(horizontal="center", vertical="center", wrap_text=True)
    cell.border = thin_border()

def style_data_cell(cell, bold=False, number_format=None, alt_row=False):
    cell.font = Font(name="Calibri", size=10, bold=bold)
    if alt_row:
        cell.fill = PatternFill(start_color=ALT_ROW, end_color=ALT_ROW, fill_type="solid")
    cell.border = thin_border()
    cell.alignment = Alignment(vertical="center")
    if number_format:
        cell.number_format = number_format

def auto_col_width(ws, min_width=12, max_width=50):
    for col in ws.columns:
        col_letter = get_column_letter(col[0].column)
        best = max(len(str(c.value or "")) for c in col)
        ws.column_dimensions[col_letter].width = min(max(best + 3, min_width), max_width)

def read_sheet_data(wb, sheet_name):
    """Return list-of-lists of all rows (including header) from a sheet."""
    ws = wb[sheet_name]
    data = []
    for row in ws.iter_rows():
        data.append([cell.value for cell in row])
    return data

def average_numeric_rows(all_data_lists):
    """
    Given a list of data matrices (one per trial), average numeric values row-by-row, col-by-col.
    Non-numeric cells keep the value from trial 1.
    """
    if not all_data_lists:
        return []
    n_trials = len(all_data_lists)
    n_rows = len(all_data_lists[0])
    n_cols = len(all_data_lists[0][0]) if n_rows > 0 else 0
    result = []
    for r in range(n_rows):
        row_out = []
        for c in range(n_cols):
            vals = [all_data_lists[t][r][c] for t in range(n_trials)
                    if r < len(all_data_lists[t]) and c < len(all_data_lists[t][r])]
            numeric_vals = [v for v in vals if isinstance(v, (int, float)) and v is not None]
            if numeric_vals:
                row_out.append(sum(numeric_vals) / len(numeric_vals))
            else:
                row_out.append(vals[0] if vals else None)
        result.append(row_out)
    return result

def write_metrics_sheet(ws, headers, avg_rows, freeze_row=2):
    """Write a metrics sheet with styled headers and alternating row colours."""
    # Header
    ws.row_dimensions[1].height = 28
    for c_idx, h in enumerate(headers, start=1):
        cell = ws.cell(row=1, column=c_idx, value=h)
        style_header_cell(cell)

    # Data rows (skip header row which is index 0 in avg_rows)
    for r_idx, row in enumerate(avg_rows[1:], start=2):
        ws.row_dimensions[r_idx].height = 18
        is_alt = (r_idx % 2 == 0)
        for c_idx, val in enumerate(row, start=1):
            cell = ws.cell(row=r_idx, column=c_idx, value=val)
            fmt = None
            if c_idx == 1:  # Relative Time
                fmt = '#,##0'
            elif c_idx >= 3 and isinstance(val, float):
                fmt = '0.0000'
            style_data_cell(cell, number_format=fmt, alt_row=is_alt)

    if freeze_row:
        ws.freeze_panes = f"A{freeze_row}"
    auto_col_width(ws)

def write_db_audit_averaged(ws, avg_total, avg_completed, avg_cancelled, avg_zombie, avg_unresolved, timestamp_str):
    """Write the Database Audit sheet in averaged format."""
    b = thin_border()
    # Title
    ws.merge_cells("A1:F1")
    ws["A1"] = "DATABASE INTEGRITY SUMMARY (AVERAGED)"
    ws["A1"].font = Font(name="Calibri", size=12, bold=True, color=WHITE)
    ws["A1"].fill = PatternFill(start_color=HEADER_BLUE, end_color=HEADER_BLUE, fill_type="solid")
    ws["A1"].alignment = Alignment(horizontal="center", vertical="center")
    ws.row_dimensions[1].height = 28

    summary_rows = [
        ("Audit Timestamp",              f"{timestamp_str} (Averaged Summary)"),
        ("Total Orders",                 round(avg_total)),
        ("Consistent Completed",         round(avg_completed)),
        ("Consistent Cancelled",         round(avg_cancelled)),
        ("Inconsistent Sagas (Zombie)",  round(avg_zombie)),
        ("Unresolved/Transient Sagas",   round(avg_unresolved)),
    ]
    for r_offset, (k, v) in enumerate(summary_rows, start=2):
        ws.row_dimensions[r_offset].height = 20
        ca = ws.cell(row=r_offset, column=1, value=k)
        cb = ws.cell(row=r_offset, column=2, value=v)
        ca.font = Font(name="Calibri", size=10, bold=True)
        ca.border = b
        cb.font = Font(name="Calibri", size=10)
        cb.border = b
        if isinstance(v, int):
            cb.number_format = '#,##0'

    # Spacer
    spacer_row = 2 + len(summary_rows) + 1

    # Details header
    ws.merge_cells(start_row=spacer_row, start_column=1, end_row=spacer_row, end_column=6)
    c = ws.cell(row=spacer_row, column=1, value="INCONSISTENT / UNRESOLVED SAGA DETAILS")
    c.font = Font(name="Calibri", size=11, bold=True, color=WHITE)
    c.fill = PatternFill(start_color=HEADER_RED, end_color=HEADER_RED, fill_type="solid")
    c.alignment = Alignment(horizontal="center", vertical="center")
    ws.row_dimensions[spacer_row].height = 24

    details_row = spacer_row + 1
    ws.cell(row=details_row, column=1,
            value="Detailed inconsistency list is available in the individual trial reports.").font = \
        Font(name="Calibri", size=10, italic=True)
    ws.row_dimensions[details_row].height = 18

    auto_col_width(ws)

def write_summary_metrics_sheet(ws, exp_key, exp_label, avg_mttc, avg_comp_rate, avg_total,
                                  avg_zombie, p95_mttc):
    """Write the Summary Metrics sheet (executive view)."""
    b = thin_border()

    ws.merge_cells("A1:B1")
    ws["A1"] = "EXECUTIVE SUMMARY PERFORMANCE METRICS"
    ws["A1"].font = Font(name="Calibri", size=12, bold=True, color=WHITE)
    ws["A1"].fill = PatternFill(start_color=SUMMARY_BLUE, end_color=SUMMARY_BLUE, fill_type="solid")
    ws["A1"].alignment = Alignment(horizontal="center", vertical="center")
    ws.row_dimensions[1].height = 30

    rows = [
        ("Experiment Name",              exp_label),
        ("Total Sagas Created (Avg)",    round(avg_total)),
        ("Saga Completion Rate (%)",     f"{avg_comp_rate:.2f}%"),
        ("Zombie Sagas (Avg)",           round(avg_zombie)),
        ("Mean Time to Complete (Avg MTTC)", f"{avg_mttc:.3f} seconds"),
        ("P95 Saga MTTC (Interval)",     f"{p95_mttc:.3f} seconds"),
        ("Mean Time to Recovery (MTTR)", MTTR_MAP.get(exp_key, "N/A")),
    ]
    for r_offset, (k, v) in enumerate(rows, start=2):
        ws.row_dimensions[r_offset].height = 22
        ca = ws.cell(row=r_offset, column=1, value=k)
        cb = ws.cell(row=r_offset, column=2, value=v)
        ca.font = Font(name="Calibri", size=10, bold=True)
        ca.border = b
        ca.fill = PatternFill(start_color=LIGHT_GRAY, end_color=LIGHT_GRAY, fill_type="solid")
        cb.font = Font(name="Calibri", size=10)
        cb.border = b

    ws.column_dimensions["A"].width = 38
    ws.column_dimensions["B"].width = 32

def generate_experiment_average(exp_key, exp_label):
    """Generate the per-experiment averaged Excel workbook."""
    print(f"\n>>> Processing {exp_label} ...")
    trial_workbooks = []
    trial_audit_data = []  # (total, completed, cancelled, zombie, unresolved, timestamp)

    for run in range(1, 4):
        fpath = os.path.join(RUNS_DIR, f"{exp_key}_run{run}.xlsx")
        if not os.path.exists(fpath):
            print(f"  [MISSING] {fpath} — skipping")
            continue
        wb = openpyxl.load_workbook(fpath)
        trial_workbooks.append(wb)

        # Read DB audit
        ws_db = wb["Database Audit"]
        total      = ws_db.cell(row=3, column=2).value or 0
        completed  = ws_db.cell(row=4, column=2).value or 0
        cancelled  = ws_db.cell(row=5, column=2).value or 0
        zombie     = ws_db.cell(row=6, column=2).value or 0
        unresolved = ws_db.cell(row=7, column=2).value or 0
        timestamp  = ws_db.cell(row=2, column=2).value or ""
        trial_audit_data.append((int(total), int(completed), int(cancelled), int(zombie), int(unresolved), str(timestamp)))
        print(f"  Trial {run}: Total={total}, Completed={completed}, Cancelled={cancelled}, Zombie={zombie}, Unresolved={unresolved}")

    if not trial_workbooks:
        print(f"  No data found — skipping.")
        return None

    # Average DB audit
    avg_total      = sum(t[0] for t in trial_audit_data) / len(trial_audit_data)
    avg_completed  = sum(t[1] for t in trial_audit_data) / len(trial_audit_data)
    avg_cancelled  = sum(t[2] for t in trial_audit_data) / len(trial_audit_data)
    avg_zombie     = sum(t[3] for t in trial_audit_data) / len(trial_audit_data)
    avg_unresolved = sum(t[4] for t in trial_audit_data) / len(trial_audit_data)
    ts_str = trial_audit_data[-1][5]  # use last trial timestamp

    # Average each metrics sheet
    sheets_to_avg = ["Saga Metrics", "Infrastructure Metrics", "Messaging Metrics"]
    avg_sheets = {}
    for sheet_name in sheets_to_avg:
        all_data = [read_sheet_data(wb, sheet_name) for wb in trial_workbooks if sheet_name in wb.sheetnames]
        if all_data:
            avg_sheets[sheet_name] = average_numeric_rows(all_data)

    # Compute MTTC stats from Saga Metrics (column 7 = MTTC)
    saga_avg = avg_sheets.get("Saga Metrics", [])
    mttc_vals = [row[6] for row in saga_avg[1:] if len(row) > 6 and isinstance(row[6], (int, float))]
    avg_mttc = sum(mttc_vals) / len(mttc_vals) if mttc_vals else 0.0
    sorted_mttc = sorted(mttc_vals)
    p95_idx = max(0, int(len(sorted_mttc) * 0.95) - 1)
    p95_mttc = sorted_mttc[p95_idx] if sorted_mttc else 0.0

    # Completion rate (column 3)
    comp_vals = [row[2] for row in saga_avg[1:] if len(row) > 2 and isinstance(row[2], (int, float))]
    avg_comp_rate = sum(comp_vals) / len(comp_vals) if comp_vals else 0.0

    print(f"  Avg MTTC={avg_mttc:.4f}s  P95={p95_mttc:.4f}s  Comp={avg_comp_rate:.2f}%  Zombie={avg_zombie:.1f}")

    # Build averaged workbook (Summary Metrics first, then data sheets)
    out_wb = Workbook()

    # Sheet 1: Summary Metrics
    ws_summary = out_wb.active
    ws_summary.title = "Summary Metrics"
    write_summary_metrics_sheet(ws_summary, exp_key, exp_label, avg_mttc, avg_comp_rate,
                                 avg_total, avg_zombie, p95_mttc)

    # Sheet 2-4: Averaged time-series metrics
    for sheet_name in sheets_to_avg:
        if sheet_name not in avg_sheets:
            continue
        ws_new = out_wb.create_sheet(sheet_name)
        avg_data = avg_sheets[sheet_name]
        headers = avg_data[0] if avg_data else []
        write_metrics_sheet(ws_new, headers, avg_data)

    # Sheet 5: Database Audit
    ws_db_out = out_wb.create_sheet("Database Audit")
    write_db_audit_averaged(ws_db_out, avg_total, avg_completed, avg_cancelled,
                             avg_zombie, avg_unresolved, ts_str)

    out_path = os.path.join(RUNS_DIR, f"{exp_key}_average.xlsx")
    out_wb.save(out_path)
    print(f"  Saved: {out_path}")

    return {
        "exp_key": exp_key,
        "exp_label": exp_label,
        "avg_mttc": avg_mttc,
        "p95_mttc": p95_mttc,
        "avg_comp_rate": avg_comp_rate,
        "avg_total": avg_total,
        "avg_completed": avg_completed,
        "avg_cancelled": avg_cancelled,
        "avg_zombie": avg_zombie,
        "avg_unresolved": avg_unresolved,
    }

def generate_full_summary(all_summaries):
    """Generate choreography_full_average.xlsx — a cross-experiment comparison workbook."""
    out_wb = Workbook()
    ws = out_wb.active
    ws.title = "Cross-Experiment Summary"
    b = thin_border()

    # Title
    ws.merge_cells("A1:I1")
    ws["A1"] = "CHOREOGRAPHY STACK — FULL EXPERIMENT COMPARISON (AVERAGED ACROSS 3 TRIALS)"
    ws["A1"].font = Font(name="Calibri", size=13, bold=True, color=WHITE)
    ws["A1"].fill = PatternFill(start_color=SUMMARY_BLUE, end_color=SUMMARY_BLUE, fill_type="solid")
    ws["A1"].alignment = Alignment(horizontal="center", vertical="center")
    ws.row_dimensions[1].height = 32

    headers = [
        "Experiment", "Avg MTTC (s)", "P95 MTTC (s)", "Avg Completion (%)",
        "Avg Total Sagas", "Avg Completed", "Avg Cancelled", "Zombie Sagas", "Unresolved"
    ]
    ws.row_dimensions[2].height = 28
    for c_idx, h in enumerate(headers, start=1):
        cell = ws.cell(row=2, column=c_idx, value=h)
        style_header_cell(cell, bg=HEADER_BLUE)

    for r_offset, s in enumerate(all_summaries, start=3):
        ws.row_dimensions[r_offset].height = 22
        is_alt = (r_offset % 2 == 0)
        row_data = [
            s["exp_label"],
            round(s["avg_mttc"], 4),
            round(s["p95_mttc"], 4),
            round(s["avg_comp_rate"], 2),
            round(s["avg_total"]),
            round(s["avg_completed"]),
            round(s["avg_cancelled"]),
            round(s["avg_zombie"]),
            round(s["avg_unresolved"]),
        ]
        for c_idx, val in enumerate(row_data, start=1):
            cell = ws.cell(row=r_offset, column=c_idx, value=val)
            bold = (c_idx == 1)
            fmt = None
            if c_idx in (2, 3):
                fmt = '0.0000'
            elif c_idx == 4:
                fmt = '0.00'
            elif c_idx >= 5:
                fmt = '#,##0'
            style_data_cell(cell, bold=bold, number_format=fmt, alt_row=is_alt)

    ws.freeze_panes = "A3"
    auto_col_width(ws, min_width=18)

    # Second sheet: per-metric delta vs baseline
    ws2 = out_wb.create_sheet("Delta vs Baseline")
    ws2.merge_cells("A1:E1")
    ws2["A1"] = "PERFORMANCE DELTA vs BASELINE (Choreography Stack)"
    ws2["A1"].font = Font(name="Calibri", size=12, bold=True, color=WHITE)
    ws2["A1"].fill = PatternFill(start_color=HEADER_BLUE, end_color=HEADER_BLUE, fill_type="solid")
    ws2["A1"].alignment = Alignment(horizontal="center", vertical="center")
    ws2.row_dimensions[1].height = 28

    delta_headers = ["Experiment", "MTTC Delta (s)", "MTTC Multiplier (×)", "Completion Rate Drop (%)", "Consistency Maintained?"]
    ws2.row_dimensions[2].height = 26
    for c_idx, h in enumerate(delta_headers, start=1):
        cell = ws2.cell(row=2, column=c_idx, value=h)
        style_header_cell(cell)

    baseline = all_summaries[0]
    for r_offset, s in enumerate(all_summaries, start=3):
        ws2.row_dimensions[r_offset].height = 22
        is_alt = (r_offset % 2 == 0)
        mttc_delta = s["avg_mttc"] - baseline["avg_mttc"]
        mttc_mult  = s["avg_mttc"] / baseline["avg_mttc"] if baseline["avg_mttc"] > 0 else 0
        comp_drop  = baseline["avg_comp_rate"] - s["avg_comp_rate"]
        consistent = "✓ YES" if round(s["avg_zombie"]) == 0 and round(s["avg_unresolved"]) == 0 else "✗ NO"

        row_vals = [s["exp_label"], round(mttc_delta, 4), round(mttc_mult, 2), round(comp_drop, 2), consistent]
        fmts = [None, '0.0000', '0.00×', '0.00', None]
        for c_idx, (val, fmt) in enumerate(zip(row_vals, fmts), start=1):
            cell = ws2.cell(row=r_offset, column=c_idx, value=val)
            style_data_cell(cell, bold=(c_idx == 1), number_format=fmt, alt_row=is_alt)
            if c_idx == 5:  # consistency
                if "YES" in str(val):
                    cell.font = Font(name="Calibri", size=10, bold=True, color="375623")
                else:
                    cell.font = Font(name="Calibri", size=10, bold=True, color="C00000")

    ws2.freeze_panes = "A3"
    auto_col_width(ws2, min_width=20)

    out_path = os.path.join(RUNS_DIR, "choreography_full_average.xlsx")
    out_wb.save(out_path)
    print(f"\n>>> Saved combined report: {out_path}")

def main():
    print("=" * 70)
    print("Choreography Stack — Average Report Generator")
    print("=" * 70)
    all_summaries = []
    for exp_key, exp_label in EXPERIMENTS:
        result = generate_experiment_average(exp_key, exp_label)
        if result:
            all_summaries.append(result)

    if all_summaries:
        generate_full_summary(all_summaries)

    print("\n" + "=" * 70)
    print("FINAL SUMMARY")
    print("=" * 70)
    print(f"{'Experiment':<38} | {'Avg MTTC':>10} | {'P95 MTTC':>10} | {'Comp %':>7} | {'Zombie':>6}")
    print("-" * 80)
    for s in all_summaries:
        print(f"  {s['exp_label']:<36} | {s['avg_mttc']:>10.4f} | {s['p95_mttc']:>10.4f} | {s['avg_comp_rate']:>7.2f} | {s['avg_zombie']:>6.1f}")
    print("=" * 70)
    print("\nDone! All average reports saved to:", RUNS_DIR)

if __name__ == "__main__":
    main()
