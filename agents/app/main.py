from fastapi import FastAPI

from app.core.config import get_settings
from app.routers.health import router as health_router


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
    app.include_router(health_router)
    return app


app = create_app()
