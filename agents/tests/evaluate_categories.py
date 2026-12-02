"""Evaluate line-item categorization accuracy on the 40 clean synthetic invoices."""

from __future__ import annotations

import json
from pathlib import Path
import sys

from app.agents.categorizer import categorize_invoice
from app.core.config import get_settings
from app.core.llm_client import GeminiClient, LlmError
from app.schemas.categorize import (
    CategorizeLineItemInput,
    CategorizeRequest,
    CategoryOption,
)

FIXTURES_DIR = Path(__file__).parent / "fixtures" / "invoices"
TARGET_ACCURACY = 0.80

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


def main() -> int:
    settings = get_settings()
    if not (settings.gemini_api_key or "").strip():
        print("GEMINI_API_KEY is not set.", file=sys.stderr)
        return 1

    expected_records = json.loads((FIXTURES_DIR / "expected.json").read_text(encoding="utf-8"))
    clean_records = [r for r in expected_records if r["seeded_error"] is None]

    llm_client = GeminiClient(settings=settings)
    total_lines = 0
    matched_lines = 0
    mismatches: list[str] = []

    for idx, rec in enumerate(clean_records, start=1):
        req = CategorizeRequest(
            vendor_name=rec["vendor_name"],
            line_items=[
                CategorizeLineItemInput(
                    line_no=item["line_no"],
                    description=item["description"],
                    line_total=item["line_total"],
                )
                for item in rec["line_items"]
            ],
            categories=SEED_CATEGORIES,
            recent_corrections=[],
        )
        try:
            res = categorize_invoice(req, llm_client)
        except LlmError as exc:
            print(f"[{idx}/{len(clean_records)}] {rec['filename']} -> ERROR: {exc}", flush=True)
            total_lines += len(rec["line_items"])
            continue

        by_line = {item.line_no: item.category_name for item in res.items}
        inv_hits = 0
        for item in rec["line_items"]:
            total_lines += 1
            actual = by_line.get(item["line_no"])
            expected_cat = item["expected_category"]
            if actual == expected_cat:
                matched_lines += 1
                inv_hits += 1
            else:
                mismatches.append(f"{rec['filename']}#{item['line_no']} ({item['description']}): {actual} != {expected_cat}")
        print(f"[{idx}/{len(clean_records)}] {rec['filename']} -> {inv_hits}/{len(rec['line_items'])}", flush=True)

    accuracy = matched_lines / total_lines if total_lines else 0.0
    print("-" * 52)
    print(f"Category accuracy (model={llm_client.model_name}): {matched_lines}/{total_lines} ({accuracy * 100:.1f}%)")
    if mismatches:
        print("Sample mismatches:")
        for line in mismatches[:10]:
            print("  " + line)
    return 0 if accuracy >= TARGET_ACCURACY else 2


if __name__ == "__main__":
    raise SystemExit(main())
