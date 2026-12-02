from pydantic import BaseModel, Field


class ReportCategoryBreakdown(BaseModel):
    category: str = Field(max_length=80)
    amount: float
    invoice_count: int = Field(ge=0)


class ReportVendorBreakdown(BaseModel):
    vendor: str = Field(max_length=255)
    amount: float
    invoice_count: int = Field(ge=0)


class ReportRequest(BaseModel):
    period: str = Field(pattern=r"^\d{4}-\d{2}$")
    currency: str = Field(default="USD", min_length=3, max_length=3)
    total_spend: float
    approved_count: int = Field(ge=0)
    auto_approved_count: int = Field(ge=0)
    needs_review_count: int = Field(ge=0)
    rejected_count: int = Field(ge=0)
    previous_month_spend: float | None = None
    by_category: list[ReportCategoryBreakdown] = Field(default_factory=list)
    top_vendors: list[ReportVendorBreakdown] = Field(default_factory=list)


class LlmReportOutput(BaseModel):
    narrative: str = Field(min_length=10, max_length=2000)


class ReportResponse(BaseModel):
    narrative: str
    model: str
