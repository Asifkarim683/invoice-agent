import hmac
from fastapi import Depends, Header, HTTPException, status

from app.core.config import Settings, get_settings


def verify_internal_key(
    x_internal_key: str | None = Header(default=None, alias="X-Internal-Key"),
    settings: Settings = Depends(get_settings),
) -> None:
    """Validate the internal shared key using constant-time comparison."""
    expected = settings.agent_internal_key
    if not expected or not x_internal_key or not hmac.compare_digest(x_internal_key, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Unauthorized",
        )
