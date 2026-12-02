from pydantic import BaseModel, Field, field_validator


class CategorizeLineItemInput(BaseModel):
    """Input line item to categorize."""

    line_no: int = Field(ge=1)
    description: str = Field(min_length=1, max_length=500)
    line_total: float | None = None


class CategoryOption(BaseModel):
    """Admin-managed active category option."""

    name: str = Field(min_length=1, max_length=60)
    description: str | None = Field(default=None, max_length=255)


class CategoryCorrectionExample(BaseModel):
    """Recent human category correction used as a few-shot example."""

    vendor_name: str | None = Field(default=None, max_length=255)
    description: str = Field(min_length=1, max_length=500)
    category_name: str = Field(min_length=1, max_length=60)


class CategorizeRequest(BaseModel):
    """Request body for POST /v1/categorize."""

    vendor_name: str | None = Field(default=None, max_length=255)
    line_items: list[CategorizeLineItemInput] = Field(default_factory=list)
    categories: list[CategoryOption] = Field(min_length=1)
    recent_corrections: list[CategoryCorrectionExample] = Field(default_factory=list)


class CategorizedLineItem(BaseModel):
    """Categorized line item returned by the LLM and validated server-side."""

    line_no: int = Field(ge=1)
    category_name: str = Field(min_length=1, max_length=60)
    confidence: float = Field(ge=0.0, le=1.0)

    @field_validator("category_name")
    @classmethod
    def clean_category_name(cls, value: str) -> str:
        return " ".join(value.strip().split())


class LlmCategorizeOutput(BaseModel):
    """Structured LLM output for line-item categorization."""

    items: list[CategorizedLineItem] = Field(default_factory=list)


class CategorizeResponse(BaseModel):
    """API response returned by POST /v1/categorize."""

    items: list[CategorizedLineItem] = Field(default_factory=list)
    model: str
