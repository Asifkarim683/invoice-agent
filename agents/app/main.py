import logging
import uuid
from fastapi import FastAPI, Request, Response

from app.core.config import get_settings
from app.routers.extract import router as extract_router
from app.routers.health import router as health_router

logger = logging.getLogger(__name__)


def create_app() -> FastAPI:
    """Create and configure the FastAPI application."""
    settings = get_settings()
    docs_url = None if settings.app_env == "production" else "/docs"
    redoc_url = None if settings.app_env == "production" else "/redoc"

    app = FastAPI(
        title="Invoice Agent Service",
        version="0.1.0",
        docs_url=docs_url,
        redoc_url=redoc_url,
    )

    @app.middleware("http")
    async def attach_request_id(request: Request, call_next) -> Response:
        request_id = request.headers.get("X-Request-Id") or str(uuid.uuid4())
        response = await call_next(request)
        response.headers["X-Request-Id"] = request_id
        logger.info(
            "method=%s path=%s status=%s request_id=%s",
            request.method,
            request.url.path,
            response.status_code,
            request_id,
        )
        return response

    app.include_router(health_router)
    app.include_router(extract_router)
    return app


app = create_app()
