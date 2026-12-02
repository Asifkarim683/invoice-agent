from dataclasses import dataclass
from io import BytesIO
import logging

import pymupdf
from PIL import Image, UnidentifiedImageError
import pytesseract

logger = logging.getLogger(__name__)

MIN_TEXT_CHARS = 40
MIN_IMAGE_WIDTH = 200
MIN_IMAGE_HEIGHT = 200
MAX_PDF_PAGES = 10
MAX_RENDER_PAGES = 5

_PDF_MAGIC = b"%PDF-"
_PNG_MAGIC = b"\x89PNG\r\n\x1a\n"
_JPEG_MAGIC = b"\xff\xd8\xff"


class DocumentReadError(Exception):
    """Raised when an uploaded file fails validation or cannot be parsed."""


@dataclass(frozen=True)
class ExtractedDocument:
    """Intermediate document payload passed to the extraction agent."""

    method: str
    text: str
    images: list[tuple[bytes, str]]


def detect_mime_from_magic(data: bytes) -> str:
    """Identify supported document MIME type purely from file magic bytes."""
    if data.startswith(_PDF_MAGIC):
        return "application/pdf"
    if data.startswith(_PNG_MAGIC):
        return "image/png"
    if data.startswith(_JPEG_MAGIC):
        return "image/jpeg"
    raise DocumentReadError("Unsupported or invalid file format. Allowed types: PDF, PNG, JPG.")


def _run_ocr(image_bytes: bytes, ocr_language: str) -> str:
    """Run Tesseract OCR on image bytes, returning empty text if binary is unavailable."""
    try:
        with Image.open(BytesIO(image_bytes)) as img:
            if img.mode not in ("RGB", "L"):
                img = img.convert("RGB")
            return pytesseract.image_to_string(img, lang=ocr_language).strip()
    except pytesseract.TesseractNotFoundError:
        logger.warning("Tesseract binary not found; falling back to multimodal image input.")
        return ""
    except Exception as exc:  # pragma: no cover - defensive OCR guard
        logger.warning("OCR step failed (%s); falling back to multimodal image input.", type(exc).__name__)
        return ""


def _parse_pdf(data: bytes, ocr_language: str) -> ExtractedDocument:
    try:
        doc = pymupdf.open(stream=data, filetype="pdf")
    except Exception as exc:
        raise DocumentReadError("Unable to read PDF file.") from exc

    try:
        if doc.needs_pass:
            raise DocumentReadError("Password-protected PDF files are not supported.")
        if doc.page_count == 0:
            raise DocumentReadError("PDF file contains no pages.")

        pages_to_read = min(doc.page_count, MAX_PDF_PAGES)
        page_texts: list[str] = []
        for idx in range(pages_to_read):
            page_texts.append(doc[idx].get_text("text", sort=True) or "")

        combined_text = "\n".join(page_texts).strip()
        non_ws_len = len("".join(combined_text.split()))
        if non_ws_len >= MIN_TEXT_CHARS:
            return ExtractedDocument(method="pdf_text", text=combined_text, images=[])

        rendered_images: list[tuple[bytes, str]] = []
        ocr_chunks: list[str] = []
        pages_to_render = min(doc.page_count, MAX_RENDER_PAGES)
        for idx in range(pages_to_render):
            pixmap = doc[idx].get_pixmap(dpi=200)
            png_bytes = pixmap.tobytes("png")
            rendered_images.append((png_bytes, "image/png"))
            ocr_text = _run_ocr(png_bytes, ocr_language)
            if ocr_text:
                ocr_chunks.append(ocr_text)

        merged_ocr = "\n".join(ocr_chunks).strip()
        method = "pdf_ocr" if len("".join(merged_ocr.split())) >= MIN_TEXT_CHARS else "pdf_multimodal"
        return ExtractedDocument(method=method, text=merged_ocr, images=rendered_images)
    finally:
        doc.close()


def _parse_image(data: bytes, mime_type: str, ocr_language: str) -> ExtractedDocument:
    try:
        with Image.open(BytesIO(data)) as img:
            img.verify()
        with Image.open(BytesIO(data)) as img:
            width, height = img.size
    except (UnidentifiedImageError, OSError, ValueError) as exc:
        raise DocumentReadError("Unable to read image file.") from exc

    if width < MIN_IMAGE_WIDTH or height < MIN_IMAGE_HEIGHT:
        raise DocumentReadError(
            f"Image resolution is too low ({width}x{height}). Minimum is {MIN_IMAGE_WIDTH}x{MIN_IMAGE_HEIGHT}."
        )

    ocr_text = _run_ocr(data, ocr_language)
    method = "image_ocr" if len("".join(ocr_text.split())) >= MIN_TEXT_CHARS else "image_multimodal"
    return ExtractedDocument(method=method, text=ocr_text, images=[(data, mime_type)])


def read_document(data: bytes, max_file_mb: int, ocr_language: str) -> ExtractedDocument:
    """Validate uploaded bytes and extract text or page images for Gemini."""
    if not data:
        raise DocumentReadError("Uploaded file is empty.")

    max_bytes = max_file_mb * 1024 * 1024
    if len(data) > max_bytes:
        raise DocumentReadError(f"File exceeds maximum allowed size of {max_file_mb} MB.")

    mime_type = detect_mime_from_magic(data)
    if mime_type == "application/pdf":
        return _parse_pdf(data, ocr_language)
    return _parse_image(data, mime_type, ocr_language)
