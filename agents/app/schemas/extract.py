from datetime import date
import re
from pydantic import BaseModel, Field, field_validator


_ISO_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_CURRENCY_RE = re.compile(r"^[A-Z]{3}$")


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


class FieldConfidence(BaseModel):
    """Per-field extraction confidence scores in [0.0, 1.0]."""

    vendor_name: float = Field(ge=0.0, le=1.0)
    invoice_number: float = Field(ge=0.0, le=1.0)
    invoice_date: float = Field(ge=0.0, le=1.0)
    due_date: float = Field(ge=0.0, le=1.0)
    currency: float = Field(ge=0.0, le=1.0)
    subtotal: float = Field(ge=0.0, le=1.0)
    tax_amount: float = Field(ge=0.0, le=1.0)
    total_amount: float = Field(ge=0.0, le=1.0)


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
        return text if text else None

    @field_validator("invoice_date", "due_date", mode="before")
    @classmethod
    def validate_iso_date(cls, value: object) -> str | None:
        if value is None:
            return None
        text = str(value).strip()
        if not text:
            return None
        if not _ISO_DATE_RE.match(text):
            raise ValueError("Date must be in YYYY-MM-DD format")
        date.fromisoformat(text)
        return text

    @field_validator("currency", mode="before")
    @classmethod
    def normalize_currency(cls, value: object) -> str | None:
        if value is None:
            return None
        text = str(value).strip().upper()
        if not text:
            return None
        if not _CURRENCY_RE.match(text):
            raise ValueError("Currency must be a 3-letter ISO 4217 code")
        return text


class ExtractResponse(BaseModel):
    """API response returned by POST /v1/extract."""

    vendor_name: str | None = None
    invoice_number: str | None = None
    invoice_date: str | None = None
    due_date: str | None = None
    currency: str | None = None
    subtotal: float | None = None
    tax_amount: float | None = None
    total_amount: float | None = None
    line_items: list[ExtractedLineItem] = Field(default_factory=list)
    field_confidence: FieldConfidence
    overall_confidence: float = Field(ge=0.0, le=1.0)
    extraction_method: str
    model: str
