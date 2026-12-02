from typing import Literal
from pydantic import BaseModel, Field


class ValidateLineItemInput(BaseModel):
    """Line item included in LLM consistency validation."""

    line_no: int = Field(ge=1)
    description: str = Field(min_length=1, max_length=500)
    quantity: float | None = None
    unit_price: float | None = None
    line_total: float


class VendorHistorySummary(BaseModel):
    """Aggregated vendor history passed from Spring Boot (no raw prior invoices)."""

    invoice_count: int = Field(ge=0)
    mean_total: float | None = None
    min_total: float | None = None
    max_total: float | None = None
    currencies: list[str] = Field(default_factory=list)


class ValidateRequest(BaseModel):
    """Request body for POST /v1/validate."""

    vendor_name: str | None = Field(default=None, max_length=255)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = None
    due_date: str | None = None
    currency: str | None = None
    subtotal: float | None = None
    tax_amount: float | None = None
    total_amount: float | None = None
    line_items: list[ValidateLineItemInput] = Field(default_factory=list)
    vendor_history: VendorHistorySummary = Field(default_factory=lambda: VendorHistorySummary(invoice_count=0))


class LlmValidationFinding(BaseModel):
    """Single semantic validation finding."""

    rule_code: Literal["LLM_CONSISTENCY"] = "LLM_CONSISTENCY"
    severity: Literal["WARNING", "INFO"]
    passed: bool
    message: str = Field(min_length=1, max_length=500)


class LlmValidateOutput(BaseModel):
    """Structured LLM output for semantic validation."""

    findings: list[LlmValidationFinding] = Field(default_factory=list)


class ValidateResponse(BaseModel):
    """API response returned by POST /v1/validate."""

    findings: list[LlmValidationFinding] = Field(default_factory=list)
    model: str
