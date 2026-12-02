from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status

from app.agents.categorizer import categorize_invoice
from app.agents.extractor import extract_invoice
from app.agents.reporter import generate_monthly_report
from app.agents.validator import validate_invoice_semantics
from app.core.config import Settings, get_settings
from app.core.document import DocumentReadError, read_document
from app.core.llm_client import (
    GeminiClient,
    LlmBusyError,
    LlmOutputError,
    LlmUnavailableError,
    get_llm_client,
)
from app.core.security import verify_internal_key
from app.schemas.categorize import CategorizeRequest, CategorizeResponse
from app.schemas.extract import ExtractResponse
from app.schemas.report import ReportRequest, ReportResponse
from app.schemas.validate import ValidateRequest, ValidateResponse

router = APIRouter(
    prefix="/v1",
    tags=["agents"],
    dependencies=[Depends(verify_internal_key)],
)


def _map_llm_error(exc: Exception) -> HTTPException:
    if isinstance(exc, LlmBusyError):
        return HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service busy. Please try again later.",
        )
    if isinstance(exc, LlmUnavailableError):
        return HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service is unavailable.",
        )
    return HTTPException(
        status_code=status.HTTP_502_BAD_GATEWAY,
        detail="Unable to process AI agent output.",
    )


@router.post("/extract", response_model=ExtractResponse)
def extract_endpoint(
    file: UploadFile = File(...),
    settings: Settings = Depends(get_settings),
    llm_client: GeminiClient = Depends(get_llm_client),
) -> ExtractResponse:
    """Extract structured invoice data from an uploaded PDF or image file."""
    max_bytes = settings.max_file_mb * 1024 * 1024
    data = file.file.read(max_bytes + 1)
    if len(data) > max_bytes:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"File exceeds maximum allowed size of {settings.max_file_mb} MB.",
        )

    try:
        document = read_document(
            data=data,
            max_file_mb=settings.max_file_mb,
            ocr_language=settings.ocr_language,
        )
    except DocumentReadError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(exc),
        ) from exc

    try:
        return extract_invoice(document=document, llm_client=llm_client)
    except (LlmBusyError, LlmUnavailableError, LlmOutputError) as exc:
        raise _map_llm_error(exc) from exc


@router.post("/categorize", response_model=CategorizeResponse)
def categorize_endpoint(
    request: CategorizeRequest,
    llm_client: GeminiClient = Depends(get_llm_client),
) -> CategorizeResponse:
    """Assign expense categories to invoice line items."""
    try:
        return categorize_invoice(request=request, llm_client=llm_client)
    except (LlmBusyError, LlmUnavailableError, LlmOutputError) as exc:
        raise _map_llm_error(exc) from exc


@router.post("/validate", response_model=ValidateResponse)
def validate_endpoint(
    request: ValidateRequest,
    llm_client: GeminiClient = Depends(get_llm_client),
) -> ValidateResponse:
    """Run LLM semantic consistency check on extracted invoice fields."""
    try:
        return validate_invoice_semantics(request=request, llm_client=llm_client)
    except (LlmBusyError, LlmUnavailableError, LlmOutputError) as exc:
        raise _map_llm_error(exc) from exc


@router.post("/report", response_model=ReportResponse)
def report_endpoint(
    request: ReportRequest,
    llm_client: GeminiClient = Depends(get_llm_client),
) -> ReportResponse:
    """Generate an executive summary narrative from aggregated monthly figures."""
    try:
        return generate_monthly_report(request=request, llm_client=llm_client)
    except (LlmBusyError, LlmUnavailableError, LlmOutputError) as exc:
        raise _map_llm_error(exc) from exc
