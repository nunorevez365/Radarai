# /backend/schemas.py
from datetime import datetime
from enum import Enum
from typing import Dict, List, Optional
from pydantic import BaseModel, ConfigDict, Field


class SignalEnum(str, Enum):
    GREEN = "GREEN"
    YELLOW = "YELLOW"
    RED = "RED"


class OriginEnum(str, Enum):
    UE = "UE"
    CHINA_IOSS = "CHINA_IOSS"
    PT_LOCAL = "PT_LOCAL"


class SaturationEnum(str, Enum):
    LOW = "LOW"
    MEDIUM = "MEDIUM"
    HIGH = "HIGH"


class CategoryEnum(str, Enum):
    TECH = "TECH"
    AUTO = "AUTO"
    TOOLS = "TOOLS"
    HOME = "HOME"
    OTHER = "OTHER"


class SortByEnum(str, Enum):
    SCORE_DESC = "score_desc"
    PROFIT_DESC = "profit_desc"
    ROI_DESC = "roi_desc"
    PRICE_ASC = "price_asc"
    NEWEST = "newest"


class DiagnosticEngineCheck(BaseModel):
    normalized_model: str
    signal: SignalEnum
    net_profit_eur: float
    roi_percent: float


class HealthDiagnosticPayload(BaseModel):
    mode: str = "DIAGNOSTIC_TEST_ONLY"
    scoring_engine_ok: bool
    normalizer_ok: bool
    ad_generator_ok: bool
    sample_engine_check: DiagnosticEngineCheck
    note: str = "Teste isolado em memória; nenhum registo foi gravado na base de dados."


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str
    database_ok: bool
    last_scan_at: Optional[datetime] = None
    last_scan_status: str
    scan_in_progress: bool
    active_deals_count: int
    green_deals_count: int
    connectors: Dict[str, str]
    diagnostic: Optional[HealthDiagnosticPayload] = None


class DealResponse(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    external_id: str
    title: str
    normalized_model: str
    brand: str
    category: CategoryEnum
    store_name: str
    source_connector: str
    source_url: str
    image_url: Optional[str] = None
    origin: OriginEnum
    buy_price_eur: float
    previous_price_eur: Optional[float] = None
    shipping_cost_eur: float
    total_cost_eur: float
    pt_store_min_price_eur: Optional[float] = None
    pt_store_name: Optional[str] = None
    kuantokusta_url: str
    olx_median_price_eur: Optional[float] = None
    olx_min_valid_price_eur: Optional[float] = None
    olx_competitors_count: int
    olx_search_url: str
    saturation_level: SaturationEnum
    quick_sale_price_eur: float
    negotiation_buffer_eur: float
    net_profit_eur: float
    roi_percent: float
    pt_price_ratio: Optional[float] = None
    score: int
    signal: SignalEnum
    decision_reason: str
    detected_at: datetime
    updated_at: datetime


class DealsListResponse(BaseModel):
    total: int
    last_scan_at: Optional[datetime] = None
    items: List[DealResponse]


class ScanTriggerResponse(BaseModel):
    started: bool
    already_running: bool
    message: str
    triggered_at: datetime


class AnalyzeRequest(BaseModel):
    query_or_url: str = Field(..., min_length=2, max_length=600)
    buy_price: float = Field(..., gt=0.0, le=50000.0)
    shipping_cost: float = Field(default=0.0, ge=0.0, le=5000.0)
    origin: OriginEnum = Field(default=OriginEnum.UE)


class AnalyzeResponse(BaseModel):
    input_query: str
    normalized_model: str
    brand: str
    category: CategoryEnum
    origin: OriginEnum
    buy_price_eur: float
    shipping_cost_eur: float
    total_cost_eur: float
    pt_store_min_price_eur: Optional[float] = None
    pt_store_name: Optional[str] = None
    kuantokusta_url: str
    olx_median_price_eur: Optional[float] = None
    olx_min_valid_price_eur: Optional[float] = None
    olx_competitors_count: int
    olx_search_url: str
    olx_sample_prices: List[float] = Field(default_factory=list)
    saturation_level: SaturationEnum
    quick_sale_price_eur: float
    negotiation_buffer_eur: float
    net_profit_eur: float
    roi_percent: float
    pt_price_ratio: Optional[float] = None
    score: int
    signal: SignalEnum
    decision_reason: str
    warnings: List[str] = Field(default_factory=list)
    analyzed_at: datetime


class GenerateAdRequest(BaseModel):
    normalized_model: str = Field(..., min_length=2, max_length=255)
    brand: str = Field(default="", max_length=120)
    category: CategoryEnum = Field(default=CategoryEnum.OTHER)
    condition: str = Field(default="Novo / Selado", max_length=80)
    target_sale_price_eur: float = Field(..., gt=0.0, le=50000.0)
    pt_store_min_price_eur: Optional[float] = Field(default=None, ge=0.0, le=50000.0)
    location: str = Field(default="Entrega em mão / Envio CTT Expresso 24h", max_length=140)
    extra_notes: str = Field(default="", max_length=400)


class GenerateAdResponse(BaseModel):
    olx_title: str
    olx_description: str
    marketplace_description: str
    suggested_list_price: float
    min_acceptable_price: float
    generated_by: str


class AlertDealItem(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    title: str
    normalized_model: str
    origin: OriginEnum
    store_name: str
    total_cost_eur: float
    quick_sale_price_eur: float
    net_profit_eur: float
    roi_percent: float
    score: int
    signal: SignalEnum
    detected_at: datetime


class LatestAlertsResponse(BaseModel):
    server_time: datetime
    count: int
    alerts: List[AlertDealItem]
