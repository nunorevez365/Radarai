# /backend/auth.py
import secrets
from fastapi import Header, HTTPException, status

from config import get_settings


def verify_api_key(x_api_key: str | None = Header(default=None, alias="X-API-Key")) -> str:
    settings = get_settings()
    configured_key = settings.api_key.strip()

    if not configured_key or configured_key == "SUBSTITUI_POR_UMA_CHAVE_SECRETA_FORTE_MIN_32_CHARS":
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Servidor sem API_KEY configurada no ficheiro .env.",
        )

    if not x_api_key or not secrets.compare_digest(x_api_key.strip(), configured_key):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Chave de API inválida ou em falta no cabeçalho X-API-Key.",
        )

    return x_api_key.strip()
