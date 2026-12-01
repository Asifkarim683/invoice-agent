import logging
import random
import threading
import time
from typing import Callable, TypeVar

from google import genai
from google.genai import errors as genai_errors
from google.genai import types
import httpx
from pydantic import BaseModel, ValidationError

from app.core.config import Settings, get_settings

logger = logging.getLogger(__name__)

T = TypeVar("T", bound=BaseModel)

_DEFAULT_MODEL = "gemini-3.5-flash-lite"
_RETRYABLE_STATUS_CODES = {429, 500, 502, 503, 504}


class LlmError(Exception):
    """Base error for safe LLM failures."""


class LlmBusyError(LlmError):
    """Raised when rate limits or transient provider errors exhaust retries."""


class LlmUnavailableError(LlmError):
    """Raised when the LLM provider is misconfigured or rejects credentials."""


class LlmOutputError(LlmError):
    """Raised when the LLM fails to produce schema-valid output after retry."""


class GeminiClient:
    """Single provider client wrapper for all Gemini API calls."""

    def __init__(
        self,
        settings: Settings | None = None,
        client_factory: Callable[[str, int], genai.Client] | None = None,
        sleep_fn: Callable[[float], None] = time.sleep,
    ) -> None:
        self._settings = settings or get_settings()
        self._max_concurrency = max(1, self._settings.agent_llm_max_concurrency)
        self._max_retries = max(0, self._settings.agent_llm_max_retries)
        self._timeout_ms = max(1, self._settings.agent_llm_timeout_seconds) * 1000
        self._semaphore = threading.BoundedSemaphore(value=self._max_concurrency)
        self._sleep = sleep_fn
        self._client_factory = client_factory or self._default_client_factory
        self._client: genai.Client | None = None
        self._client_lock = threading.Lock()

    @property
    def model_name(self) -> str:
        model = (self._settings.gemini_model or "").strip()
        return model if model else _DEFAULT_MODEL

    @staticmethod
    def _default_client_factory(api_key: str, timeout_ms: int) -> genai.Client:
        return genai.Client(
            api_key=api_key,
            http_options=types.HttpOptions(timeout=timeout_ms),
        )

    def _get_client(self) -> genai.Client:
        api_key = (self._settings.gemini_api_key or "").strip()
        if not api_key:
            raise LlmUnavailableError("AI service is unavailable.")
        with self._client_lock:
            if self._client is None:
                self._client = self._client_factory(api_key, self._timeout_ms)
            return self._client

    def _build_parts(self, text_prompt: str, attachments: list[tuple[bytes, str]]) -> list[types.Part | str]:
        parts: list[types.Part | str] = [text_prompt]
        for data, mime_type in attachments:
            parts.append(types.Part.from_bytes(data=data, mime_type=mime_type))
        return parts

    def _invoke_with_backoff(
        self,
        system_instruction: str,
        contents: list[types.Part | str],
        response_schema: type[T],
    ) -> str:
        client = self._get_client()
        model = self.model_name
        config = types.GenerateContentConfig(
            system_instruction=system_instruction,
            temperature=0.0,
            response_mime_type="application/json",
            response_schema=response_schema,
        )

        last_exc: Exception | None = None
        for attempt in range(self._max_retries + 1):
            with self._semaphore:
                try:
                    response = client.models.generate_content(
                        model=model,
                        contents=contents,
                        config=config,
                    )
                    return response.text or ""
                except genai_errors.APIError as exc:
                    status_code = getattr(exc, "code", None)
                    logger.warning("Gemini API error status=%s attempt=%d", status_code, attempt + 1)
                    if status_code in _RETRYABLE_STATUS_CODES and attempt < self._max_retries:
                        last_exc = exc
                    elif status_code in _RETRYABLE_STATUS_CODES:
                        raise LlmBusyError("AI service busy. Please try again later.") from exc
                    else:
                        raise LlmUnavailableError("AI service is unavailable.") from exc
                except (TimeoutError, httpx.TimeoutException, httpx.TransportError) as exc:
                    logger.warning("Gemini request timed out or transport failed (%s) attempt=%d", type(exc).__name__, attempt + 1)
                    if attempt < self._max_retries:
                        last_exc = exc
                    else:
                        raise LlmBusyError("AI service busy. Please try again later.") from exc
                except Exception as exc:
                    logger.warning("Unexpected Gemini client failure (%s)", type(exc).__name__)
                    raise LlmUnavailableError("AI service is unavailable.") from exc

            delay = min(16.0, float(2**attempt)) + random.uniform(0.0, 0.5)
            self._sleep(delay)

        raise LlmBusyError("AI service busy. Please try again later.") from last_exc

    def generate_structured(
        self,
        *,
        system_instruction: str,
        user_prompt: str,
        response_schema: type[T],
        attachments: list[tuple[bytes, str]] | None = None,
    ) -> T:
        """Call Gemini with strict JSON schema output and retry once on invalid output."""
        media = attachments or []
        contents = self._build_parts(user_prompt, media)

        raw_text = self._invoke_with_backoff(system_instruction, contents, response_schema)
        try:
            return response_schema.model_validate_json(raw_text)
        except (ValidationError, ValueError) as first_err:
            logger.warning("Gemini output validation failed (%s); retrying once.", type(first_err).__name__)

        repair_prompt = (
            f"{user_prompt}\n\n"
            "Your previous response did not match the required JSON schema. "
            "Return valid JSON only matching the schema exactly."
        )
        retry_contents = self._build_parts(repair_prompt, media)
        retry_text = self._invoke_with_backoff(system_instruction, retry_contents, response_schema)
        try:
            return response_schema.model_validate_json(retry_text)
        except (ValidationError, ValueError) as second_err:
            logger.warning("Gemini retry output validation failed (%s).", type(second_err).__name__)
            raise LlmOutputError("Unable to extract structured data from document.") from second_err


_default_client: GeminiClient | None = None
_default_client_lock = threading.Lock()


def get_llm_client() -> GeminiClient:
    """Return a shared GeminiClient instance for request handling."""
    global _default_client
    with _default_client_lock:
        if _default_client is None:
            _default_client = GeminiClient()
        return _default_client


def reset_llm_client() -> None:
    """Reset the cached default LLM client (used in tests)."""
    global _default_client
    with _default_client_lock:
        _default_client = None
