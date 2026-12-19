# /backend/config.py
from functools import lru_cache
from typing import List
from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    app_name: str = "RadarFlip PT API"
    app_version: str = "1.0.0"
    app_env: str = Field(default="production", alias="APP_ENV")
    log_level: str = Field(default="INFO", alias="LOG_LEVEL")

    api_key: str = Field(default="", alias="API_KEY")
    database_url: str = Field(default="sqlite:///./radarflip.db", alias="DATABASE_URL")
    cors_allowed_origins_raw: str = Field(default="", alias="CORS_ALLOWED_ORIGINS")

    scan_interval_minutes: int = Field(default=20, ge=5, le=1440, alias="SCAN_INTERVAL_MINUTES")
    scan_max_buy_price_eur: float = Field(default=200.0, ge=10.0, le=5000.0, alias="SCAN_MAX_BUY_PRICE_EUR")

    http_timeout_seconds: float = Field(default=15.0, ge=3.0, le=60.0, alias="HTTP_TIMEOUT_SECONDS")
    scraper_min_delay_seconds: float = Field(default=1.2, ge=0.2, le=10.0, alias="SCRAPER_MIN_DELAY_SECONDS")

    gemini_api_key: str = Field(default="", alias="GEMINI_API_KEY")
    gemini_model: str = Field(default="gemini-2.5-flash", alias="GEMINI_MODEL")

    aliexpress_app_key: str = Field(default="", alias="ALIEXPRESS_APP_KEY")
    aliexpress_app_secret: str = Field(default="", alias="ALIEXPRESS_APP_SECRET")
    aliexpress_tracking_id: str = Field(default="", alias="ALIEXPRESS_TRACKING_ID")

    @property
    def cors_allowed_origins(self) -> List[str]:
        if not self.cors_allowed_origins_raw.strip():
            return []
        return [
            origin.strip()
            for origin in self.cors_allowed_origins_raw.split(",")
            if origin.strip() and origin.strip() != "*"
        ]

    @property
    def aliexpress_enabled(self) -> bool:
        return bool(self.aliexpress_app_key.strip() and self.aliexpress_app_secret.strip())

    @property
    def gemini_enabled(self) -> bool:
        return bool(self.gemini_api_key.strip())


@lru_cache
def get_settings() -> Settings:
    return Settings()
