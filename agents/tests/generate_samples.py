"""Deterministic generator for the 50 synthetic invoices and expected.json."""

from __future__ import annotations

from datetime import date, timedelta
from io import BytesIO
import json
from pathlib import Path
import random

import pymupdf
from PIL import Image, ImageDraw, ImageFont

FIXTURES_DIR = Path(__file__).parent / "fixtures" / "invoices"

VENDORS = [
    "Northwind Cloud Systems Inc.",
    "Brightleaf Office Supplies LLC",
    "Harborview Legal Partners LLP",
    "Cascade Utility & Power Co.",
    "Summit Travel & Air Group",
    "PixelForge Marketing Studio",
    "Oakridge Commercial Properties",
    "Bistro Verde Catering Ltd.",
    "Apex Hardware & Gear Corp.",
    "Meridian Logistics Services",
    "BlueSky Analytics Corp.",
    "Greenway Facilities Maintenance",
]

CURRENCIES = [
    ("USD", "$"),
    ("EUR", "EUR "),
    ("GBP", "GBP "),
    ("CAD", "CAD "),
    ("AUD", "AUD "),
]

LINE_CATALOG = [
    ("Cloud Server Hosting - Standard Tier", "Software and Subscriptions", 45.0, 220.0),
    ("SaaS Team License Renewal", "Software and Subscriptions", 29.0, 149.0),
    ("Ergonomic Mesh Office Chair", "Equipment", 180.0, 420.0),
    ("27-inch LED Workstation Monitor", "Equipment", 210.0, 390.0),
    ("A4 Copy Paper Case (5000 sheets)", "Office Supplies", 32.0, 58.0),
    ("Laser Printer Toner Cartridge", "Office Supplies", 65.0, 115.0),
    ("Domestic Roundtrip Airfare", "Travel", 240.0, 680.0),
    ("Hotel Accommodation (Per Night)", "Travel", 145.0, 290.0),
    ("Quarterly Tax & Compliance Advisory", "Professional Services", 350.0, 950.0),
    ("Contract Review Legal Consultation", "Professional Services", 280.0, 720.0),
    ("Search Engine Ad Campaign Management", "Marketing", 300.0, 850.0),
    ("Product Launch Print Collateral", "Marketing", 120.0, 340.0),
    ("Monthly Electricity & Grid Usage", "Utilities", 95.0, 310.0),
    ("Fiber Business Internet Service", "Utilities", 85.0, 175.0),
    ("Client Strategy Working Lunch", "Meals and Entertainment", 60.0, 195.0),
    ("Suite 400 Monthly Office Lease", "Rent", 1200.0, 2400.0),
    ("Express Document Courier Fee", "Other", 18.0, 55.0),
]

LAYOUTS = ["classic", "modern", "twocolumn", "compact", "grid"]
DATE_FORMATS = ["iso", "dmy_mon", "mdy_slash"]
TAX_RATES = [0.0, 0.05, 0.08, 0.10, 0.20]


def _format_date(d: date, style: str) -> str:
    if style == "iso":
        return d.isoformat()
    if style == "dmy_mon":
        return d.strftime("%d %b %Y")
    return d.strftime("%m/%d/%Y")


def _load_pil_font(size: int, bold: bool = False) -> ImageFont.ImageFont:
    candidates = (
        ["arialbd.ttf", "DejaVuSans-Bold.ttf", "LiberationSans-Bold.ttf"]
        if bold
        else ["arial.ttf", "DejaVuSans.ttf", "LiberationSans-Regular.ttf"]
    )
    for name in candidates:
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def _render_invoice_image(spec: dict) -> Image.Image:
    """Render a crisp synthetic invoice onto a 1240x1754 RGB image."""
    width, height = 1240, 1754
    img = Image.new("RGB", (width, height), "white")
    draw = ImageDraw.Draw(img)

    title_font = _load_pil_font(34, bold=True)
    header_font = _load_pil_font(22, bold=True)
    body_font = _load_pil_font(19, bold=False)
    small_font = _load_pil_font(16, bold=False)

    layout = spec["layout"]
    sym = spec["currency_symbol"]
    date_style = spec["date_style"]

    accent = {
        "classic": (15, 23, 42),
        "modern": (15, 118, 110),
        "twocolumn": (30, 64, 175),
        "compact": (51, 65, 85),
        "grid": (17, 94, 89),
    }[layout]

    y = 70
    if layout in ("modern", "twocolumn"):
        draw.rectangle([0, 0, width, 24], fill=accent)
        y = 75

    draw.text((70, y), spec["vendor_name"], fill=accent, font=title_font)
    draw.text((920, y), "INVOICE", fill=accent, font=title_font)
    y += 56
    draw.text((70, y), f"100 Commerce Way, Suite {100 + spec['index']}", fill=(71, 85, 105), font=small_font)
    draw.text((70, y + 24), "billing@synthetic-vendor.example", fill=(71, 85, 105), font=small_font)

    meta_x = 800 if layout != "twocolumn" else 760
    if spec["invoice_number"] is not None:
        draw.text((meta_x, y), f"Invoice No: {spec['invoice_number']}", fill=(15, 23, 42), font=body_font)
        y_meta = y + 30
    else:
        y_meta = y

    inv_date_str = _format_date(date.fromisoformat(spec["invoice_date"]), date_style)
    draw.text((meta_x, y_meta), f"Invoice Date: {inv_date_str}", fill=(15, 23, 42), font=body_font)
    y_meta += 30
    if spec["due_date"] is not None:
        due_date_str = _format_date(date.fromisoformat(spec["due_date"]), date_style)
        draw.text((meta_x, y_meta), f"Due Date: {due_date_str}", fill=(15, 23, 42), font=body_font)
        y_meta += 30
    draw.text((meta_x, y_meta), f"Currency: {spec['currency']}", fill=(15, 23, 42), font=body_font)

    y = max(y + 90, y_meta + 40)
    draw.line([70, y, width - 70, y], fill=(203, 213, 225), width=2)
    y += 24
    draw.text((70, y), "Bill To: Acme Demo Operations", fill=(15, 23, 42), font=body_font)
    y += 50

    # Table header
    draw.rectangle([70, y, width - 70, y + 42], fill=(241, 245, 249))
    draw.text((84, y + 10), "#", fill=accent, font=header_font)
    draw.text((140, y + 10), "Description", fill=accent, font=header_font)
    draw.text((740, y + 10), "Qty", fill=accent, font=header_font)
    draw.text((860, y + 10), "Unit Price", fill=accent, font=header_font)
    draw.text((1030, y + 10), "Amount", fill=accent, font=header_font)
    y += 52

    for item in spec["line_items"]:
        draw.text((84, y), str(item["line_no"]), fill=(15, 23, 42), font=body_font)
        draw.text((140, y), item["description"][:48], fill=(15, 23, 42), font=body_font)
        draw.text((740, y), f"{item['quantity']:g}", fill=(15, 23, 42), font=body_font)
        draw.text((860, y), f"{sym}{item['unit_price']:.2f}", fill=(15, 23, 42), font=body_font)
        draw.text((1030, y), f"{sym}{item['line_total']:.2f}", fill=(15, 23, 42), font=body_font)
        y += 38
        if layout == "grid":
            draw.line([70, y - 6, width - 70, y - 6], fill=(226, 232, 240), width=1)

    y += 26
    draw.line([720, y, width - 70, y], fill=(203, 213, 225), width=2)
    y += 22

    draw.text((820, y), "Subtotal:", fill=(51, 65, 85), font=body_font)
    draw.text((1030, y), f"{sym}{spec['subtotal']:.2f}", fill=(15, 23, 42), font=body_font)
    y += 34
    draw.text((820, y), "Tax:", fill=(51, 65, 85), font=body_font)
    draw.text((1030, y), f"{sym}{spec['tax_amount']:.2f}", fill=(15, 23, 42), font=body_font)
    y += 40
    draw.line([820, y - 6, width - 70, y - 6], fill=accent, width=2)
    draw.text((820, y + 4), "Total:", fill=accent, font=header_font)
    draw.text((1030, y + 4), f"{sym}{spec['total_amount']:.2f}", fill=accent, font=header_font)

    if spec.get("footer_note"):
        draw.text((70, height - 110), spec["footer_note"], fill=(100, 116, 139), font=small_font)

    return img


def _render_digital_pdf(spec: dict, out_path: Path) -> None:
    """Create a text-layer digital PDF using PyMuPDF."""
    doc = pymupdf.open()
    page = doc.new_page(width=595, height=842)
    sym = spec["currency_symbol"]
    date_style = spec["date_style"]
    layout = spec["layout"]

    color_map = {
        "classic": (0.06, 0.09, 0.16),
        "modern": (0.06, 0.46, 0.43),
        "twocolumn": (0.12, 0.25, 0.69),
        "compact": (0.20, 0.25, 0.33),
        "grid": (0.07, 0.37, 0.35),
    }
    accent = color_map[layout]

    if layout in ("modern", "twocolumn"):
        page.draw_rect(pymupdf.Rect(0, 0, 595, 12), color=accent, fill=accent)

    page.insert_text((40, 54), spec["vendor_name"], fontsize=17, fontname="helv", color=accent)
    page.insert_text((455, 54), "INVOICE", fontsize=18, fontname="helv", color=accent)
    page.insert_text((40, 74), f"100 Commerce Way, Suite {100 + spec['index']}", fontsize=9, fontname="helv", color=(0.3, 0.35, 0.42))
    page.insert_text((40, 88), "billing@synthetic-vendor.example", fontsize=9, fontname="helv", color=(0.3, 0.35, 0.42))

    y_meta = 74
    if spec["invoice_number"] is not None:
        page.insert_text((360, y_meta), f"Invoice Number: {spec['invoice_number']}", fontsize=10, fontname="helv")
        y_meta += 16
    inv_date_str = _format_date(date.fromisoformat(spec["invoice_date"]), date_style)
    page.insert_text((360, y_meta), f"Invoice Date: {inv_date_str}", fontsize=10, fontname="helv")
    y_meta += 16
    if spec["due_date"] is not None:
        due_date_str = _format_date(date.fromisoformat(spec["due_date"]), date_style)
        page.insert_text((360, y_meta), f"Due Date: {due_date_str}", fontsize=10, fontname="helv")
        y_meta += 16
    page.insert_text((360, y_meta), f"Currency: {spec['currency']}", fontsize=10, fontname="helv")

    y = max(130, y_meta + 24)
    page.draw_line((40, y), (555, y), color=(0.8, 0.84, 0.88), width=1)
    y += 18
    page.insert_text((40, y), "Bill To: Acme Demo Operations", fontsize=10, fontname="helv")
    y += 28

    page.draw_rect(pymupdf.Rect(40, y - 12, 555, y + 8), color=(0.95, 0.96, 0.98), fill=(0.95, 0.96, 0.98))
    page.insert_text((46, y + 2), "#", fontsize=10, fontname="helv", color=accent)
    page.insert_text((74, y + 2), "Description", fontsize=10, fontname="helv", color=accent)
    page.insert_text((345, y + 2), "Qty", fontsize=10, fontname="helv", color=accent)
    page.insert_text((400, y + 2), "Unit Price", fontsize=10, fontname="helv", color=accent)
    page.insert_text((485, y + 2), "Total", fontsize=10, fontname="helv", color=accent)
    y += 24

    for item in spec["line_items"]:
        page.insert_text((46, y), str(item["line_no"]), fontsize=9.5, fontname="helv")
        page.insert_text((74, y), item["description"][:48], fontsize=9.5, fontname="helv")
        page.insert_text((345, y), f"{item['quantity']:g}", fontsize=9.5, fontname="helv")
        page.insert_text((400, y), f"{sym}{item['unit_price']:.2f}", fontsize=9.5, fontname="helv")
        page.insert_text((485, y), f"{sym}{item['line_total']:.2f}", fontsize=9.5, fontname="helv")
        y += 20

    y += 16
    page.draw_line((360, y), (555, y), color=(0.8, 0.84, 0.88), width=1)
    y += 18
    page.insert_text((390, y), f"Subtotal: {sym}{spec['subtotal']:.2f}", fontsize=10, fontname="helv")
    y += 18
    page.insert_text((390, y), f"Tax: {sym}{spec['tax_amount']:.2f}", fontsize=10, fontname="helv")
    y += 22
    page.insert_text((390, y), f"Total: {sym}{spec['total_amount']:.2f}", fontsize=12, fontname="helv", color=accent)

    if spec.get("footer_note"):
        page.insert_text((40, 790), spec["footer_note"], fontsize=8.5, fontname="helv", color=(0.4, 0.45, 0.52))

    doc.save(out_path)
    doc.close()


def _render_scanned_pdf(spec: dict, out_path: Path) -> None:
    """Create an image-only PDF (no text layer) to test OCR/multimodal fallback."""
    img = _render_invoice_image(spec)
    buf = BytesIO()
    img.save(buf, format="PNG")
    doc = pymupdf.open()
    page = doc.new_page(width=595, height=842)
    page.insert_image(pymupdf.Rect(0, 0, 595, 842), stream=buf.getvalue())
    doc.save(out_path)
    doc.close()


def _build_invoice_spec(
    idx: int,
    rng: random.Random,
    *,
    line_count: int,
    fmt: str,
    seeded_error: str | None = None,
    duplicate_of: dict | None = None,
) -> dict:
    if duplicate_of is not None:
        ext = "pdf" if fmt in ("digital_pdf", "scanned_pdf") else fmt
        spec = {
            **duplicate_of,
            "index": idx,
            "filename": f"invoice_{idx:02d}.{ext}",
            "format": fmt,
            "layout": LAYOUTS[idx % len(LAYOUTS)],
            "seeded_error": "DUPLICATE_INVOICE",
        }
        return spec

    vendor_name = VENDORS[(idx - 1) % len(VENDORS)]
    currency, sym = CURRENCIES[(idx - 1) % len(CURRENCIES)]
    layout = LAYOUTS[(idx - 1) % len(LAYOUTS)]
    date_style = DATE_FORMATS[(idx - 1) % len(DATE_FORMATS)]
    base_date = date(2026, 1, 10) + timedelta(days=(idx * 7) % 280)

    if seeded_error == "FUTURE_DATE":
        inv_date = date(2028, 6, 15) + timedelta(days=idx)
    else:
        inv_date = base_date

    due_date = None if idx % 5 == 0 else inv_date + timedelta(days=30)
    invoice_number = None if seeded_error == "MISSING_REQUIRED_FIELD" else f"INV-2026-{1000 + idx}"

    line_items = []
    subtotal_calc = 0.0
    for line_no in range(1, line_count + 1):
        desc, cat, lo, hi = rng.choice(LINE_CATALOG)
        qty = float(rng.choice([1, 1, 2, 3, 5]))
        unit_price = round(rng.uniform(lo, hi), 2)
        line_total = round(qty * unit_price, 2)
        subtotal_calc = round(subtotal_calc + line_total, 2)
        line_items.append(
            {
                "line_no": line_no,
                "description": desc,
                "quantity": qty,
                "unit_price": unit_price,
                "line_total": line_total,
                "expected_category": cat,
            }
        )

    tax_rate = TAX_RATES[(idx - 1) % len(TAX_RATES)]
    subtotal = round(subtotal_calc + 25.00, 2) if seeded_error == "LINE_SUM_MISMATCH" else subtotal_calc
    tax_amount = round(subtotal * tax_rate, 2)
    total_amount = round(subtotal + tax_amount, 2)
    if seeded_error == "TOTAL_MISMATCH":
        total_amount = round(total_amount + 50.00, 2)

    ext = "pdf" if fmt in ("digital_pdf", "scanned_pdf") else fmt
    return {
        "index": idx,
        "filename": f"invoice_{idx:02d}.{ext}",
        "format": fmt,
        "layout": layout,
        "date_style": date_style,
        "vendor_name": vendor_name,
        "invoice_number": invoice_number,
        "invoice_date": inv_date.isoformat(),
        "due_date": due_date.isoformat() if due_date else None,
        "currency": currency,
        "currency_symbol": sym,
        "subtotal": subtotal,
        "tax_amount": tax_amount,
        "total_amount": total_amount,
        "line_items": line_items,
        "seeded_error": seeded_error,
        "footer_note": "Thank you for your business. Payment terms: Net 30.",
    }


def generate_all(output_dir: Path = FIXTURES_DIR) -> list[dict]:
    """Generate 50 synthetic invoices (40 clean, 10 seeded errors) and expected.json."""
    output_dir.mkdir(parents=True, exist_ok=True)
    rng = random.Random(42)

    # 40 clean formats: 24 digital_pdf, 6 scanned_pdf, 6 png, 4 jpg
    clean_formats = (
        ["digital_pdf"] * 24
        + ["scanned_pdf"] * 6
        + ["png"] * 6
        + ["jpg"] * 4
    )
    rng.shuffle(clean_formats)
    line_counts = [1, 2, 3, 4, 5, 6, 8, 10, 12]

    specs: list[dict] = []
    for idx in range(1, 41):
        lc = line_counts[(idx - 1) % len(line_counts)]
        specs.append(_build_invoice_spec(idx, rng, line_count=lc, fmt=clean_formats[idx - 1]))

    # 10 seeded errors per testing.md:
    # 3 wrong totals, 2 duplicates, 2 future dates, 2 missing invoice numbers, 1 line-sum mismatch
    error_configs = [
        (41, "digital_pdf", "TOTAL_MISMATCH", None),
        (42, "png", "TOTAL_MISMATCH", None),
        (43, "digital_pdf", "TOTAL_MISMATCH", None),
        (44, "digital_pdf", "DUPLICATE_INVOICE", specs[0]),
        (45, "jpg", "DUPLICATE_INVOICE", specs[4]),
        (46, "digital_pdf", "FUTURE_DATE", None),
        (47, "scanned_pdf", "FUTURE_DATE", None),
        (48, "digital_pdf", "MISSING_REQUIRED_FIELD", None),
        (49, "png", "MISSING_REQUIRED_FIELD", None),
        (50, "digital_pdf", "LINE_SUM_MISMATCH", None),
    ]
    for idx, fmt, err, dup_ref in error_configs:
        specs.append(
            _build_invoice_spec(
                idx,
                rng,
                line_count=(idx % 4) + 2,
                fmt=fmt,
                seeded_error=err,
                duplicate_of=dup_ref,
            )
        )

    expected_records = []
    for spec in specs:
        out_path = output_dir / spec["filename"]
        fmt = spec["format"]
        if fmt == "digital_pdf":
            _render_digital_pdf(spec, out_path)
        elif fmt == "scanned_pdf":
            _render_scanned_pdf(spec, out_path)
        elif fmt == "png":
            _render_invoice_image(spec).save(out_path, format="PNG")
        elif fmt == "jpg":
            _render_invoice_image(spec).save(out_path, format="JPEG", quality=92)

        expected_records.append(
            {
                "filename": spec["filename"],
                "format": fmt,
                "seeded_error": spec["seeded_error"],
                "vendor_name": spec["vendor_name"],
                "invoice_number": spec["invoice_number"],
                "invoice_date": spec["invoice_date"],
                "due_date": spec["due_date"],
                "currency": spec["currency"],
                "subtotal": spec["subtotal"],
                "tax_amount": spec["tax_amount"],
                "total_amount": spec["total_amount"],
                "line_items": spec["line_items"],
            }
        )

    (output_dir / "expected.json").write_text(
        json.dumps(expected_records, indent=2),
        encoding="utf-8",
    )
    return expected_records


if __name__ == "__main__":
    records = generate_all()
    print(f"Generated {len(records)} synthetic invoices in {FIXTURES_DIR}")
