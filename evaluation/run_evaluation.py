"""Reproducible evaluation harness for invoice extraction and categorization.

Run from repository root:
    python evaluation/run_evaluation.py --mode live
    python evaluation/run_evaluation.py --mode mock
"""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from datetime import datetime, timezone
from importlib.metadata import version as pkg_version
import json
import math
import os
from pathlib import Path
import platform
import random
import shutil
import statistics
import subprocess
import sys
import time
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
AGENTS_DIR = REPO_ROOT / "agents"
if str(AGENTS_DIR) not in sys.path:
    sys.path.insert(0, str(AGENTS_DIR))

from app.agents.categorizer import categorize_invoice  # noqa: E402
from app.agents.extractor import extract_invoice  # noqa: E402
from app.core.config import Settings  # noqa: E402
from app.core.document import ExtractedDocument, read_document  # noqa: E402
from app.core.llm_client import GeminiClient, LlmError  # noqa: E402
from app.schemas.categorize import (  # noqa: E402
    CategorizedLineItem,
    CategorizeLineItemInput,
    CategorizeRequest,
    CategorizeResponse,
    CategoryOption,
)
from app.schemas.extract import ExtractedLineItem, ExtractResponse, FieldConfidence  # noqa: E402

FIXTURES_DIR = AGENTS_DIR / "tests" / "fixtures" / "invoices"
RESULTS_DIR = Path(__file__).resolve().parent / "results"
DATASET_SEED = 42

SEED_CATEGORIES = [
    CategoryOption(name="Travel", description="Flights, hotels, ground transport, and trip expenses"),
    CategoryOption(name="Software and Subscriptions", description="SaaS tools, cloud hosting, and software licenses"),
    CategoryOption(name="Office Supplies", description="Paper, stationery, printer ink, and small consumables"),
    CategoryOption(name="Utilities", description="Electricity, water, gas, phone, and internet services"),
    CategoryOption(name="Professional Services", description="Legal, accounting, consulting, and contractor fees"),
    CategoryOption(name="Marketing", description="Advertising, campaigns, print collateral, and events"),
    CategoryOption(name="Meals and Entertainment", description="Client meals, team lunches, and catering"),
    CategoryOption(name="Equipment", description="Computers, monitors, furniture, and durable hardware"),
    CategoryOption(name="Rent", description="Office leases, coworking, and facility rent"),
    CategoryOption(name="Other", description="Miscellaneous business expenses"),
]


def _percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    idx = (len(ordered) - 1) * (p / 100.0)
    lo = math.floor(idx)
    hi = math.ceil(idx)
    if lo == hi:
        return ordered[lo]
    return ordered[lo] + (ordered[hi] - ordered[lo]) * (idx - lo)


def _norm_text(value: str | None) -> str | None:
    if value is None:
        return None
    cleaned = " ".join(value.strip().lower().split())
    return cleaned if cleaned else None


def _match_amount(actual: float | None, expected: float | None) -> bool:
    if actual is None and expected is None:
        return True
    if actual is None or expected is None:
        return False
    return abs(actual - expected) <= 0.01


def _load_dotenv_into_env(env_path: Path) -> None:
    if not env_path.exists():
        return
    for raw_line in env_path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        os.environ.setdefault(key.strip(), val.strip())


def _safe_git_rev() -> str:
    try:
        res = subprocess.run(
            ["git", "rev-parse", "HEAD"],
            cwd=REPO_ROOT,
            capture_output=True,
            text=True,
            check=True,
        )
        return res.stdout.strip()
    except Exception:
        return "unknown"


def _pkg_ver(name: str) -> str:
    try:
        return pkg_version(name)
    except Exception:
        return "not-installed"


def _mock_extract(rec: dict[str, Any], method: str, rng: random.Random) -> ExtractResponse:
    """Deterministic offline mock extractor cleanly labeled as mock."""
    return ExtractResponse(
        vendor_name=rec["vendor_name"],
        invoice_number=rec["invoice_number"],
        invoice_date=rec["invoice_date"],
        due_date=rec["due_date"],
        currency=rec["currency"],
        subtotal=rec["subtotal"],
        tax_amount=rec["tax_amount"],
        total_amount=rec["total_amount"],
        line_items=[
            ExtractedLineItem(
                line_no=li["line_no"],
                description=li["description"],
                quantity=li["quantity"],
                unit_price=li["unit_price"],
                line_total=li["line_total"],
            )
            for li in rec["line_items"]
        ],
        field_confidence=FieldConfidence(
            vendor_name=0.98,
            invoice_number=0.98,
            invoice_date=0.98,
            due_date=0.98,
            currency=0.98,
            subtotal=0.98,
            tax_amount=0.98,
            total_amount=0.98,
        ),
        overall_confidence=round(0.95 + rng.random() * 0.04, 3),
        extraction_method=method,
        model="mock-deterministic",
    )


def _mock_categorize(req: CategorizeRequest) -> CategorizeResponse:
    """Simple keyword baseline used exclusively in --mode mock dry runs."""
    keyword_map = [
        (("hosting", "saas", "software", "license"), "Software and Subscriptions"),
        (("chair", "monitor", "hardware", "workstation"), "Equipment"),
        (("paper", "toner", "stationery"), "Office Supplies"),
        (("airfare", "hotel", "flight"), "Travel"),
        (("tax", "legal", "advisory", "consultation"), "Professional Services"),
        (("ad ", "print", "marketing", "campaign"), "Marketing"),
        (("electricity", "fiber", "internet", "utility"), "Utilities"),
        (("lunch", "catering", "meal"), "Meals and Entertainment"),
        (("lease", "rent", "suite"), "Rent"),
    ]
    items: list[CategorizedLineItem] = []
    for li in req.line_items:
        low = li.description.lower()
        chosen = "Other"
        for kws, cat in keyword_map:
            if any(k in low for k in kws):
                chosen = cat
                break
        items.append(
            CategorizedLineItem(
                line_no=li.line_no,
                category_name=chosen,
                confidence=0.85,
            )
        )
    return CategorizeResponse(
        items=items,
        model="mock-deterministic",
    )


def run_evaluation(mode: str, model_override: str | None, seed: int) -> dict[str, Any]:
    rng = random.Random(seed)
    expected_records: list[dict[str, Any]] = json.loads(
        (FIXTURES_DIR / "expected.json").read_text(encoding="utf-8")
    )
    if seed != DATASET_SEED:
        expected_records = list(expected_records)
        rng.shuffle(expected_records)

    llm_client: GeminiClient | None = None
    model_label = "mock-deterministic"
    settings = Settings()

    if mode == "live":
        _load_dotenv_into_env(REPO_ROOT / ".env")
        settings = Settings()
        if model_override:
            settings.gemini_model = model_override
        if not (settings.gemini_api_key or "").strip():
            raise RuntimeError("GEMINI_API_KEY is required for --mode live.")
        llm_client = GeminiClient(settings=settings)
        model_label = llm_client.model_name

    # --- 1. Extraction across all 50 invoices ---
    fields = ("vendor_name", "invoice_number", "invoice_date", "total_amount", "tax_amount", "line_item_count")
    hits = {f: 0 for f in fields}
    extract_latencies: list[float] = []
    extract_latencies_by_id: dict[str, float] = {}
    extract_error_counts: Counter[str] = Counter()
    extract_examples: list[dict[str, Any]] = []
    extract_calls = 0

    for idx, rec in enumerate(expected_records, start=1):
        raw = (FIXTURES_DIR / rec["filename"]).read_bytes()
        doc: ExtractedDocument = read_document(raw, max_file_mb=settings.max_file_mb, ocr_language=settings.ocr_language)

        t0 = time.perf_counter()
        try:
            if mode == "live":
                assert llm_client is not None
                extract_calls += 1
                res = extract_invoice(doc, llm_client)
            else:
                res = _mock_extract(rec, doc.method, rng)
        except LlmError as exc:
            dt = time.perf_counter() - t0
            extract_latencies.append(dt)
            extract_latencies_by_id[rec["filename"]] = dt
            extract_error_counts["extraction_llm_error"] += 1
            extract_examples.append({
                "type": "extraction_llm_error",
                "filename": rec["filename"],
                "format": rec["format"],
                "detail": str(exc),
            })
            print(f"[EXTRACT {idx}/{len(expected_records)}] {rec['filename']} ({doc.method}) -> ERROR ({dt:.2f}s)", flush=True)
            continue

        dt = time.perf_counter() - t0
        extract_latencies.append(dt)
        extract_latencies_by_id[rec["filename"]] = dt

        checks = {
            "vendor_name": (_norm_text(res.vendor_name) == _norm_text(rec["vendor_name"]), rec["vendor_name"], res.vendor_name),
            "invoice_number": (_norm_text(res.invoice_number) == _norm_text(rec["invoice_number"]), rec["invoice_number"], res.invoice_number),
            "invoice_date": (res.invoice_date == rec["invoice_date"], rec["invoice_date"], res.invoice_date),
            "total_amount": (_match_amount(res.total_amount, rec["total_amount"]), rec["total_amount"], res.total_amount),
            "tax_amount": (_match_amount(res.tax_amount, rec["tax_amount"]), rec["tax_amount"], res.tax_amount),
            "line_item_count": (len(res.line_items) == len(rec["line_items"]), len(rec["line_items"]), len(res.line_items)),
        }
        mismatched = []
        for field_name, (ok, exp_val, act_val) in checks.items():
            if ok:
                hits[field_name] += 1
            else:
                mismatched.append(field_name)
                err_key = f"extraction_{field_name}_mismatch"
                extract_error_counts[err_key] += 1
                extract_examples.append({
                    "type": err_key,
                    "filename": rec["filename"],
                    "format": rec["format"],
                    "expected": exp_val,
                    "actual": act_val,
                })
        label = "OK" if not mismatched else f"MISMATCH({','.join(mismatched)})"
        print(f"[EXTRACT {idx}/{len(expected_records)}] {rec['filename']} ({doc.method}) -> {label} ({dt:.2f}s)", flush=True)

    # --- 2. Line-item categorization across 40 clean invoices (214 lines) ---
    clean_records = [r for r in expected_records if r["seeded_error"] is None]
    total_lines = 0
    matched_lines = 0
    cat_latencies: list[float] = []
    combined_latencies: list[float] = []
    cat_error_counts: Counter[str] = Counter()
    cat_examples: list[dict[str, Any]] = []
    tp: Counter[str] = Counter()
    fp: Counter[str] = Counter()
    fn: Counter[str] = Counter()
    support: Counter[str] = Counter()
    categorize_calls = 0

    for idx, rec in enumerate(clean_records, start=1):
        req = CategorizeRequest(
            vendor_name=rec["vendor_name"],
            line_items=[
                CategorizeLineItemInput(
                    line_no=li["line_no"],
                    description=li["description"],
                    line_total=li["line_total"],
                )
                for li in rec["line_items"]
            ],
            categories=SEED_CATEGORIES,
            recent_corrections=[],
        )
        t0 = time.perf_counter()
        try:
            if mode == "live":
                assert llm_client is not None
                categorize_calls += 1
                cres = categorize_invoice(req, llm_client)
            else:
                cres = _mock_categorize(req)
        except LlmError as exc:
            dt = time.perf_counter() - t0
            cat_latencies.append(dt)
            combined_latencies.append(extract_latencies_by_id.get(rec["filename"], 0.0) + dt)
            cat_error_counts["categorization_llm_error"] += len(rec["line_items"])
            for li in rec["line_items"]:
                total_lines += 1
                support[li["expected_category"]] += 1
                fn[li["expected_category"]] += 1
            cat_examples.append({
                "type": "categorization_llm_error",
                "filename": rec["filename"],
                "detail": str(exc),
            })
            print(f"[CATEGORIZE {idx}/{len(clean_records)}] {rec['filename']} -> ERROR ({dt:.2f}s)", flush=True)
            continue

        dt = time.perf_counter() - t0
        cat_latencies.append(dt)
        combined_latencies.append(extract_latencies_by_id.get(rec["filename"], 0.0) + dt)

        by_line = {item.line_no: item.category_name for item in cres.items}
        inv_hits = 0
        for li in rec["line_items"]:
            total_lines += 1
            exp_cat = li["expected_category"]
            act_cat = by_line.get(li["line_no"]) or "<missing>"
            support[exp_cat] += 1
            if act_cat == exp_cat:
                matched_lines += 1
                inv_hits += 1
                tp[exp_cat] += 1
            else:
                fn[exp_cat] += 1
                if act_cat != "<missing>":
                    fp[act_cat] += 1
                err_key = f"categorization_confusion:{exp_cat}->{act_cat}"
                cat_error_counts[err_key] += 1
                cat_examples.append({
                    "type": err_key,
                    "filename": rec["filename"],
                    "line_no": li["line_no"],
                    "description": li["description"],
                    "expected": exp_cat,
                    "actual": act_cat,
                })
        print(f"[CATEGORIZE {idx}/{len(clean_records)}] {rec['filename']} -> {inv_hits}/{len(rec['line_items'])} ({dt:.2f}s)", flush=True)

    per_category: dict[str, dict[str, Any]] = {}
    for cat_opt in SEED_CATEGORIES:
        cname = cat_opt.name
        c_tp = tp[cname]
        c_fp = fp[cname]
        c_fn = fn[cname]
        prec = c_tp / (c_tp + c_fp) if (c_tp + c_fp) else 0.0
        rec_score = c_tp / (c_tp + c_fn) if (c_tp + c_fn) else 0.0
        f1 = (2 * prec * rec_score / (prec + rec_score)) if (prec + rec_score) else 0.0
        per_category[cname] = {
            "support": support[cname],
            "tp": c_tp,
            "fp": c_fp,
            "fn": c_fn,
            "precision": round(prec, 4),
            "recall": round(rec_score, 4),
            "f1": round(f1, 4),
        }

    all_error_counts = Counter(extract_error_counts)
    all_error_counts.update(cat_error_counts)
    all_examples = extract_examples + cat_examples

    report: dict[str, Any] = {
        "metadata": {
            "timestamp_utc": datetime.now(timezone.utc).isoformat(),
            "git_commit": _safe_git_rev(),
            "mode": mode,
            "model": model_label,
            "seed": seed,
            "api_calls": {
                "extract": extract_calls,
                "categorize": categorize_calls,
                "total": extract_calls + categorize_calls,
            },
            "dataset": {
                "path": "agents/tests/fixtures/invoices/expected.json",
                "provenance": "Synthetic invoices generated deterministically by agents/tests/generate_samples.py (random.Random(42))",
                "total_invoices": len(expected_records),
                "clean_invoices": len(clean_records),
                "seeded_error_invoices": len(expected_records) - len(clean_records),
                "clean_line_items": total_lines,
                "formats": dict(Counter(r["format"] for r in expected_records)),
            },
            "environment": {
                "os": f"{platform.system()} {platform.release()} ({platform.version()})",
                "machine": platform.machine(),
                "processor": platform.processor(),
                "python": platform.python_version(),
                "tesseract_available": bool(shutil.which("tesseract")),
                "libraries": {
                    "google-genai": _pkg_ver("google-genai"),
                    "PyMuPDF": _pkg_ver("PyMuPDF"),
                    "pydantic": _pkg_ver("pydantic"),
                    "Pillow": _pkg_ver("Pillow"),
                    "pytesseract": _pkg_ver("pytesseract"),
                    "fastapi": _pkg_ver("fastapi"),
                },
            },
        },
        "extraction": {
            "total": len(expected_records),
            "hits": hits,
            "accuracy": {k: round(v / len(expected_records), 4) for k, v in hits.items()},
            "latency_seconds": {
                "p50": round(statistics.median(extract_latencies), 3) if extract_latencies else 0.0,
                "p95": round(_percentile(extract_latencies, 95), 3),
                "mean": round(statistics.mean(extract_latencies), 3) if extract_latencies else 0.0,
                "min": round(min(extract_latencies), 3) if extract_latencies else 0.0,
                "max": round(max(extract_latencies), 3) if extract_latencies else 0.0,
            },
        },
        "categorization": {
            "total_lines": total_lines,
            "matched_lines": matched_lines,
            "accuracy": round(matched_lines / total_lines, 4) if total_lines else 0.0,
            "per_category": per_category,
            "latency_seconds": {
                "p50": round(statistics.median(cat_latencies), 3) if cat_latencies else 0.0,
                "p95": round(_percentile(cat_latencies, 95), 3),
                "mean": round(statistics.mean(cat_latencies), 3) if cat_latencies else 0.0,
            },
        },
        "combined_clean_invoice_latency_seconds": {
            "p50": round(statistics.median(combined_latencies), 3) if combined_latencies else 0.0,
            "p95": round(_percentile(combined_latencies, 95), 3),
            "mean": round(statistics.mean(combined_latencies), 3) if combined_latencies else 0.0,
        },
        "errors": {
            "top_error_types": all_error_counts.most_common(10),
            "examples": all_examples[:10],
        },
    }
    return report


def _format_text_summary(report: dict[str, Any]) -> str:
    meta = report["metadata"]
    ext = report["extraction"]
    cat = report["categorization"]
    comb = report["combined_clean_invoice_latency_seconds"]
    lines = [
        f"Evaluation Summary (mode={meta['mode']}, model={meta['model']}, seed={meta['seed']})",
        f"Timestamp (UTC): {meta['timestamp_utc']}",
        f"Git commit: {meta['git_commit']}",
        f"OS / Python: {meta['environment']['os']} | Python {meta['environment']['python']} | Tesseract={meta['environment']['tesseract_available']}",
        f"API Calls: extract={meta['api_calls']['extract']}, categorize={meta['api_calls']['categorize']}, total={meta['api_calls']['total']}",
        f"Dataset: {meta['dataset']['total_invoices']} synthetic invoices ({meta['dataset']['clean_invoices']} clean, {meta['dataset']['seeded_error_invoices']} seeded errors, {meta['dataset']['clean_line_items']} clean lines)",
        "",
        "Extraction Per-Field Accuracy (N=50):",
    ]
    for field, hit in ext["hits"].items():
        pct = ext["accuracy"][field] * 100.0
        lines.append(f"  {field:<18} {hit:>2}/{ext['total']} ({pct:5.1f}%)")
    lines.append(
        f"Extraction Latency: p50={ext['latency_seconds']['p50']:.3f}s, p95={ext['latency_seconds']['p95']:.3f}s, mean={ext['latency_seconds']['mean']:.3f}s"
    )
    lines.append("")
    lines.append(
        f"Line-Item Categorization Accuracy (N={cat['total_lines']} lines across 40 clean invoices): {cat['matched_lines']}/{cat['total_lines']} ({cat['accuracy']*100:.2f}%)"
    )
    lines.append(
        f"Categorization Latency: p50={cat['latency_seconds']['p50']:.3f}s, p95={cat['latency_seconds']['p95']:.3f}s"
    )
    lines.append(
        f"Combined Per-Invoice AI Latency (extract+categorize): p50={comb['p50']:.3f}s, p95={comb['p95']:.3f}s"
    )
    lines.append("")
    lines.append("Per-Category Precision / Recall / F1:")
    for cname, stats in cat["per_category"].items():
        lines.append(
            f"  {cname:<28} support={stats['support']:>2} P={stats['precision']:.3f} R={stats['recall']:.3f} F1={stats['f1']:.3f}"
        )
    lines.append("")
    lines.append("Top Error Types:")
    if report["errors"]["top_error_types"]:
        for err_type, cnt in report["errors"]["top_error_types"]:
            lines.append(f"  {err_type}: {cnt}")
    else:
        lines.append("  None (0 errors)")
    lines.append("")
    lines.append("Error Examples (up to 3):")
    for ex in report["errors"]["examples"][:3]:
        lines.append(f"  - {json.dumps(ex)}")
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="Run reproducible evaluation suite for invoice-agent.")
    parser.add_argument("--mode", choices=("live", "mock"), default="live")
    parser.add_argument("--model", default=None, help="Override GEMINI_MODEL in live mode (default reads .env/Settings)")
    parser.add_argument("--seed", type=int, default=DATASET_SEED)
    args = parser.parse_args()

    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    report = run_evaluation(mode=args.mode, model_override=args.model, seed=args.seed)
    summary_txt = _format_text_summary(report)

    json_path = RESULTS_DIR / f"evaluation_report_{args.mode}.json"
    txt_path = RESULTS_DIR / f"evaluation_report_{args.mode}.txt"
    json_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    txt_path.write_text(summary_txt, encoding="utf-8")

    print("\n" + summary_txt)
    print(f"Saved JSON report to: {json_path}")
    print(f"Saved text summary to: {txt_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
