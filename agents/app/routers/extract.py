from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status

from app.agents.extractor import extract_invoice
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
from app.schemas.extract import ExtractResponse

router = APIRouter(
    prefix="/v1",
    tags=["agents"],
    dependencies=[Depends(verify_internal_key)],
)


@router.post("/extract", response_model=ExtractResponse)
def extract_endpoint(
    file: UploadFile = File(...),
    settings: Settings = Depends(get_settings),
    llm_client: GeminiClient = Depends(get_llm_client),
) -> ExtractResponse:
    """Extract structured invoice data from an uploaded PDF or image file."""
    max_bytes = settings.max_file_mb * 1024 * 1024
    # Read at most max_bytes + 1 so oversized uploads are rejected early without unbounded buffering.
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
    except LlmBusyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service busy. Please try again later.",
        ) from exc
    except LlmUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service is unavailable.",
        ) from exc
    except LlmOutputError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail="Unable to extract structured invoice data.",
        ) from exc
