# /backend/models.py
from datetime import datetime, timezone
from sqlalchemy import Boolean, DateTime, Float, Index, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from database import Base


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


class Deal(Base):
    __tablename__ = "deals"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True, autoincrement=True)
    external_id: Mapped[str] = mapped_column(String(255), unique=True, nullable=False, index=True)

    title: Mapped[str] = mapped_column(String(500), nullable=False)
    normalized_model: Mapped[str] = mapped_column(String(255), nullable=False, index=True)
    brand: Mapped[str] = mapped_column(String(120), nullable=False, default="")
    category: Mapped[str] = mapped_column(String(32), nullable=False, default="OTHER", index=True)

    store_name: Mapped[str] = mapped_column(String(120), nullable=False, default="Desconhecida")
    source_connector: Mapped[str] = mapped_column(String(64), nullable=False, index=True)
    source_url: Mapped[str] = mapped_column(String(1024), nullable=False)
    image_url: Mapped[str | None] = mapped_column(String(1024), nullable=True)

    origin: Mapped[str] = mapped_column(String(32), nullable=False, default="UE", index=True)
    buy_price_eur: Mapped[float] = mapped_column(Float, nullable=False)
    previous_price_eur: Mapped[float | None] = mapped_column(Float, nullable=True)
    shipping_cost_eur: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    total_cost_eur: Mapped[float] = mapped_column(Float, nullable=False, index=True)

    pt_store_min_price_eur: Mapped[float | None] = mapped_column(Float, nullable=True)
    pt_store_name: Mapped[str | None] = mapped_column(String(120), nullable=True)
    kuantokusta_url: Mapped[str] = mapped_column(String(1024), nullable=False, default="")

    olx_median_price_eur: Mapped[float | None] = mapped_column(Float, nullable=True)
    olx_min_valid_price_eur: Mapped[float | None] = mapped_column(Float, nullable=True)
    olx_competitors_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    olx_search_url: Mapped[str] = mapped_column(String(1024), nullable=False, default="")
    saturation_level: Mapped[str] = mapped_column(String(16), nullable=False, default="LOW")

    quick_sale_price_eur: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    negotiation_buffer_eur: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    net_profit_eur: Mapped[float] = mapped_column(Float, nullable=False, default=0.0, index=True)
    roi_percent: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    pt_price_ratio: Mapped[float | None] = mapped_column(Float, nullable=True)

    score: Mapped[int] = mapped_column(Integer, nullable=False, default=0, index=True)
    signal: Mapped[str] = mapped_column(String(16), nullable=False, default="RED", index=True)
    decision_reason: Mapped[str] = mapped_column(Text, nullable=False, default="")

    is_active: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True, index=True)
    detected_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=utc_now, index=True)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=utc_now, onupdate=utc_now)

    __table_args__ = (
        Index("ix_deals_signal_score", "signal", "score"),
        Index("ix_deals_active_detected", "is_active", "detected_at"),
    )


class ScanRun(Base):
    __tablename__ = "scan_runs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=utc_now)
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    status: Mapped[str] = mapped_column(String(32), nullable=False, default="RUNNING")
    raw_items_found: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    deals_evaluated: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    green_found: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    yellow_found: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    red_discarded: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)
