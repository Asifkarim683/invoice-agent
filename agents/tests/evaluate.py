"""Evaluation script for the 50 synthetic invoices (`python -m tests.evaluate`)."""

from __future__ import annotations

import json
from pathlib import Path
import statistics
import sys
import time
from typing import Callable

from app.agents.extractor import extract_invoice
from app.core.config import get_settings
from app.core.document import ExtractedDocument, read_document
from app.core.llm_client import GeminiClient, LlmError
from app.schemas.extract import ExtractResponse

FIXTURES_DIR = Path(__file__).parent / "fixtures" / "invoices"
TARGET_ACCURACY = 0.90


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


def evaluate_dataset(
    extractor_fn: Callable[[ExtractedDocument], ExtractResponse],
    fixtures_dir: Path = FIXTURES_DIR,
    max_file_mb: int = 10,
    ocr_language: str = "eng",
    verbose: bool = False,
) -> dict[str, object]:
    """Run extraction across all expected.json records and compute field accuracies."""
    expected_records = json.loads((fixtures_dir / "expected.json").read_text(encoding="utf-8"))
    total = len(expected_records)
    hits = {
        "vendor_name": 0,
        "invoice_number": 0,
        "invoice_date": 0,
        "total_amount": 0,
        "line_item_count": 0,
    }
    durations: list[float] = []
    failures: list[dict[str, object]] = []

    for idx, rec in enumerate(expected_records, start=1):
        file_bytes = (fixtures_dir / rec["filename"]).read_bytes()
        doc = read_document(file_bytes, max_file_mb=max_file_mb, ocr_language=ocr_language)
        start = time.perf_counter()
        try:
            result = extractor_fn(doc)
        except LlmError as exc:
            elapsed = time.perf_counter() - start
            durations.append(elapsed)
            failures.append({"filename": rec["filename"], "mismatches": {"error": str(exc)}})
            if verbose:
                print(f"[{idx}/{total}] {rec['filename']} ({doc.method}) -> ERROR: {exc} ({elapsed:.2f}s)", flush=True)
            continue

        elapsed = time.perf_counter() - start
        durations.append(elapsed)

        mismatches = {}
        if _norm_text(result.vendor_name) == _norm_text(rec["vendor_name"]):
            hits["vendor_name"] += 1
        else:
            mismatches["vendor_name"] = (rec["vendor_name"], result.vendor_name)

        if _norm_text(result.invoice_number) == _norm_text(rec["invoice_number"]):
            hits["invoice_number"] += 1
        else:
            mismatches["invoice_number"] = (rec["invoice_number"], result.invoice_number)

        if result.invoice_date == rec["invoice_date"]:
            hits["invoice_date"] += 1
        else:
            mismatches["invoice_date"] = (rec["invoice_date"], result.invoice_date)

        if _match_amount(result.total_amount, rec["total_amount"]):
            hits["total_amount"] += 1
        else:
            mismatches["total_amount"] = (rec["total_amount"], result.total_amount)

        if len(result.line_items) == len(rec["line_items"]):
            hits["line_item_count"] += 1

        if mismatches:
            failures.append({"filename": rec["filename"], "mismatches": mismatches})
        if verbose:
            status_label = "OK" if not mismatches else f"MISMATCH({','.join(mismatches.keys())})"
            print(f"[{idx}/{total}] {rec['filename']} ({doc.method}) -> {status_label} ({elapsed:.2f}s)", flush=True)

    accuracy = {field: count / total for field, count in hits.items()}
    return {
        "total": total,
        "hits": hits,
        "accuracy": accuracy,
        "median_seconds": statistics.median(durations) if durations else 0.0,
        "failures": failures,
    }


def main() -> int:
    settings = get_settings()
    if not (settings.gemini_api_key or "").strip():
        print("GEMINI_API_KEY is not set. Configure .env before running live evaluation.", file=sys.stderr)
        return 1

    llm_client = GeminiClient(settings=settings)
    summary = evaluate_dataset(
        extractor_fn=lambda doc: extract_invoice(doc, llm_client),
        max_file_mb=settings.max_file_mb,
        ocr_language=settings.ocr_language,
        verbose=True,
    )

    print(f"Evaluated {summary['total']} synthetic invoices (model={llm_client.model_name})")
    print(f"Median extraction time: {summary['median_seconds']:.2f}s")
    print("-" * 52)
    accuracy: dict[str, float] = summary["accuracy"]  # type: ignore[assignment]
    hits: dict[str, int] = summary["hits"]  # type: ignore[assignment]
    for field in ("vendor_name", "invoice_number", "invoice_date", "total_amount", "line_item_count"):
        pct = accuracy[field] * 100.0
        print(f"{field:<18} {hits[field]:>2}/{summary['total']} ({pct:5.1f}%)")

    required_fields = ("vendor_name", "invoice_number", "invoice_date", "total_amount")
    passed = all(accuracy[f] >= TARGET_ACCURACY for f in required_fields)
    if summary["failures"]:
        print("\nMismatches:")
        for item in summary["failures"]:  # type: ignore[attr-defined]
            print(f"  {item['filename']}: {item['mismatches']}")

    return 0 if passed else 2


if __name__ == "__main__":
    raise SystemExit(main())
