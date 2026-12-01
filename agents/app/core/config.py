from functools import lru_cache
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Application settings loaded from environment variables."""

    app_env: str = "development"
    agent_port: int = 8001
    agent_internal_key: str = ""
    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.5-flash-lite"
    agent_llm_max_concurrency: int = 2
    agent_llm_max_retries: int = 3
    agent_llm_timeout_seconds: int = 60
    ocr_language: str = "eng"
    max_file_mb: int = 10

    model_config = SettingsConfigDict(env_file=(".env", "../.env"), extra="ignore")


@lru_cache
def get_settings() -> Settings:
    """Return cached settings instance."""
    return Settings()
