from datetime import date, datetime
import re
from pydantic import BaseModel, Field, field_validator


_ISO_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_CURRENCY_RE = re.compile(r"^[A-Z]{3}$")
_SYMBOL_TO_CURRENCY = {
    "$": "USD",
    "US$": "USD",
    "€": "EUR",
    "£": "GBP",
    "₹": "INR",
    "RS": "INR",
    "RS.": "INR",
}
_DATE_FORMATS = (
    "%Y-%m-%d",
    "%d %b %Y",
    "%d %B %Y",
    "%b %d, %Y",
    "%B %d, %Y",
    "%b %d %Y",
    "%B %d %Y",
    "%Y/%m/%d",
    "%m/%d/%Y",
    "%d/%m/%Y",
)


def _coerce_float(value: object) -> object:
    if value is None or isinstance(value, (int, float)):
        return value
    text = str(value).strip()
    if not text:
        return None
    cleaned = re.sub(r"[,$€£₹\s]", "", text)
    return float(cleaned)


class ExtractedLineItem(BaseModel):
    """Single extracted invoice line item."""

    line_no: int = Field(ge=1)
    description: str = Field(min_length=1, max_length=500)
    quantity: float | None = None
    unit_price: float | None = None
    line_total: float

    @field_validator("description")
    @classmethod
    def clean_description(cls, value: str) -> str:
        cleaned = " ".join(value.strip().split())
        if not cleaned:
            raise ValueError("Line item description cannot be blank")
        return cleaned[:500]

    @field_validator("quantity", "unit_price", "line_total", mode="before")
    @classmethod
    def parse_line_numbers(cls, value: object) -> object:
        return _coerce_float(value)


class FieldConfidence(BaseModel):
    """Per-field extraction confidence scores in [0.0, 1.0]."""

    vendor_name: float = Field(default=0.5, ge=0.0, le=1.0)
    invoice_number: float = Field(default=0.5, ge=0.0, le=1.0)
    invoice_date: float = Field(default=0.5, ge=0.0, le=1.0)
    due_date: float = Field(default=0.5, ge=0.0, le=1.0)
    currency: float = Field(default=0.5, ge=0.0, le=1.0)
    subtotal: float = Field(default=0.5, ge=0.0, le=1.0)
    tax_amount: float = Field(default=0.5, ge=0.0, le=1.0)
    total_amount: float = Field(default=0.5, ge=0.0, le=1.0)


class ExtractedInvoice(BaseModel):
    """Structured invoice payload produced by the LLM and validated server-side."""

    vendor_name: str | None = Field(default=None, max_length=255)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = Field(
        default=None,
        description="Invoice issue date in YYYY-MM-DD format, or null if absent.",
    )
    due_date: str | None = Field(
        default=None,
        description="Invoice due date in YYYY-MM-DD format, or null if absent.",
    )
    currency: str | None = Field(
        default=None,
        description="3-letter ISO 4217 uppercase currency code (e.g., USD, EUR, GBP), or null.",
    )
    subtotal: float | None = None
    tax_amount: float | None = None
    total_amount: float | None = None
    line_items: list[ExtractedLineItem] = Field(default_factory=list)
    field_confidence: FieldConfidence
    overall_confidence: float = Field(ge=0.0, le=1.0)

    @field_validator("vendor_name", "invoice_number", mode="before")
    @classmethod
    def normalize_optional_text(cls, value: object) -> str | None:
        if value is None:
            return None
        text = " ".join(str(value).strip().split())
        if not text:
            return None
        if len(text) > 255:
            return text[:255]
        return text

    @field_validator("subtotal", "tax_amount", "total_amount", mode="before")
    @classmethod
    def parse_header_numbers(cls, value: object) -> object:
        return _coerce_float(value)

    @field_validator("invoice_date", "due_date", mode="before")
    @classmethod
    def validate_iso_date(cls, value: object) -> str | None:
        if value is None:
            return None
        text = " ".join(str(value).strip().split())
        if not text:
            return None
        if len(text) >= 10 and _ISO_DATE_RE.match(text[:10]):
            date.fromisoformat(text[:10])
            return text[:10]
        for fmt in _DATE_FORMATS:
            try:
                return datetime.strptime(text, fmt).date().isoformat()
            except ValueError:
                continue
        raise ValueError("Date must be in YYYY-MM-DD format")

    @field_validator("currency", mode="before")
    @classmethod
    def normalize_currency(cls, value: object) -> str | None:
        if value is None:
            return None
        text = str(value).strip().upper()
        if not text:
            return None
        if text in _SYMBOL_TO_CURRENCY:
            return _SYMBOL_TO_CURRENCY[text]
        if not _CURRENCY_RE.match(text):
            raise ValueError("Currency must be a 3-letter ISO 4217 code")
        return text


class ExtractResponse(BaseModel):
    """API response returned by POST /v1/extract."""

    vendor_name: str | None
    invoice_number: str | None
    invoice_date: str | None
    due_date: str | None
    currency: str | None
    subtotal: float | None
    tax_amount: float | None
    total_amount: float | None
    line_items: list[ExtractedLineItem]
    field_confidence: FieldConfidence
    overall_confidence: float
    extraction_method: str
    model: str
