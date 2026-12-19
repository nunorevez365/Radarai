# /backend/main.py
import asyncio
import logging
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import List, Optional

from fastapi import Depends, FastAPI, HTTPException, Query, status
from fastapi.middleware.cors import CORSMiddleware
from sqlalchemy import desc, func, or_
from sqlalchemy.orm import Session

from auth import verify_api_key
from config import get_settings
from database import check_database_health, get_db, init_db
from engine.ad_generator import generate_pt_ad
from engine.normalizer import normalize_product_title
from engine.scoring import evaluate_deal
from models import Deal
from scheduler import scanner_manager
from schemas import (
    AlertDealItem,
    AnalyzeRequest,
    AnalyzeResponse,
    CategoryEnum,
    DealResponse,
    DealsListResponse,
    DiagnosticEngineCheck,
    GenerateAdRequest,
    GenerateAdResponse,
    HealthDiagnosticPayload,
    HealthResponse,
    LatestAlertsResponse,
    OriginEnum,
    ScanTriggerResponse,
    SignalEnum,
    SortByEnum,
)
from validators.kuantokusta import KuantoKustaValidator
from validators.olx import OlxValidator

settings = get_settings()

logging.basicConfig(
    level=getattr(logging, settings.log_level.upper(), logging.INFO),
    format="%(asctime)s | %(levelname)s | %(name)s | %(message)s",
)
logger = logging.getLogger("radarflip.api")


@asynccontextmanager
async def lifespan(_app: FastAPI):
    logger.info("A iniciar RadarFlip PT Backend v%s...", settings.app_version)
    init_db()
    scanner_manager.start()
    yield
    logger.info("A encerrar RadarFlip PT Backend...")
    scanner_manager.shutdown()


app = FastAPI(
    title=settings.app_name,
    version=settings.app_version,
    description="Motor de arbitragem e deteção de oportunidades para revenda em Portugal.",
    lifespan=lifespan,
)

if settings.cors_allowed_origins:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_allowed_origins,
        allow_credentials=False,
        allow_methods=["GET", "POST"],
        allow_headers=["X-API-Key", "Content-Type"],
    )


@app.get("/api/health", response_model=HealthResponse, tags=["Sistema"])
async def health_check(
    diagnostic: bool = Query(
        default=False,
        description="Se true, executa Teste de Diagnóstico isolado em memória sem tocar na BD.",
    ),
    db: Session = Depends(get_db),
) -> HealthResponse:
    db_ok = check_database_health()
    active_count = 0
    green_count = 0

    if db_ok:
        active_count = (
            db.query(func.count(Deal.id))
            .filter(Deal.is_active.is_(True), Deal.signal.in_([SignalEnum.GREEN.value, SignalEnum.YELLOW.value]))
            .scalar()
            or 0
        )
        green_count = (
            db.query(func.count(Deal.id))
            .filter(Deal.is_active.is_(True), Deal.signal == SignalEnum.GREEN.value)
            .scalar()
            or 0
        )

    diagnostic_payload: Optional[HealthDiagnosticPayload] = None
    if diagnostic:
        norm = await normalize_product_title("CHOLLO Amazon JBL Flip 6 Altavoz Bluetooth 55€ envío gratis", allow_ai=False)
        scored = evaluate_deal(
            buy_price_eur=55.0,
            shipping_cost_eur=0.0,
            origin=OriginEnum.UE,
            pt_store_min_price_eur=119.99,
            olx_median_price_eur=100.0,
            olx_competitors_count=8,
        )
        ad_test = await generate_pt_ad(
            GenerateAdRequest(
                normalized_model=norm.normalized_model,
                brand=norm.brand,
                category=norm.category,
                target_sale_price_eur=scored.quick_sale_price_eur or 95.0,
                pt_store_min_price_eur=119.99,
            )
        )
        diagnostic_payload = HealthDiagnosticPayload(
            scoring_engine_ok=scored.signal == SignalEnum.GREEN and scored.net_profit_eur > 0,
            normalizer_ok="jbl" in norm.normalized_model.lower(),
            ad_generator_ok=bool(ad_test.olx_title and ad_test.olx_description),
            sample_engine_check=DiagnosticEngineCheck(
                normalized_model=norm.normalized_model,
                signal=scored.signal,
                net_profit_eur=scored.net_profit_eur,
                roi_percent=scored.roi_percent,
            ),
        )

    return HealthResponse(
        status="ok" if db_ok else "degraded",
        service=settings.app_name,
        version=settings.app_version,
        database_ok=db_ok,
        last_scan_at=scanner_manager.last_scan_at,
        last_scan_status=scanner_manager.last_scan_status,
        scan_in_progress=scanner_manager.is_running,
        active_deals_count=active_count,
        green_deals_count=green_count,
        connectors={
            "chollometro_rss": "enabled",
            "aliexpress_eu": "enabled" if settings.aliexpress_enabled else "disabled_missing_keys",
            "gemini_ai": f"enabled:{settings.gemini_model}" if settings.gemini_enabled else "disabled_using_local_heuristics",
        },
        diagnostic=diagnostic_payload,
    )


@app.get(
    "/api/deals",
    response_model=DealsListResponse,
    dependencies=[Depends(verify_api_key)],
    tags=["Radar"],
)
def list_deals(
    max_budget: Optional[float] = Query(default=None, gt=0.0, le=50000.0),
    min_profit: Optional[float] = Query(default=None, ge=-1000.0, le=50000.0),
    eu_only: bool = Query(default=False),
    signal: Optional[str] = Query(default="GREEN,YELLOW"),
    category: Optional[CategoryEnum] = Query(default=None),
    search: Optional[str] = Query(default=None, max_length=120),
    sort_by: SortByEnum = Query(default=SortByEnum.SCORE_DESC),
    limit: int = Query(default=50, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
    db: Session = Depends(get_db),
) -> DealsListResponse:
    query = db.query(Deal).filter(Deal.is_active.is_(True))

    if signal and signal.upper() != "ALL":
        requested_signals: List[str] = []
        for token in signal.upper().split(","):
            tok = token.strip()
            if tok in {s.value for s in SignalEnum}:
                requested_signals.append(tok)
        if requested_signals:
            query = query.filter(Deal.signal.in_(requested_signals))

    if max_budget is not None:
        query = query.filter(Deal.total_cost_eur <= max_budget)

    if min_profit is not None:
        query = query.filter(Deal.net_profit_eur >= min_profit)

    if eu_only:
        query = query.filter(Deal.origin.in_([OriginEnum.UE.value, OriginEnum.PT_LOCAL.value]))

    if category is not None:
        query = query.filter(Deal.category == category.value)

    if search and search.strip():
        like_term = f"%{search.strip()}%"
        query = query.filter(
            or_(
                Deal.title.ilike(like_term),
                Deal.normalized_model.ilike(like_term),
                Deal.brand.ilike(like_term),
                Deal.store_name.ilike(like_term),
            )
        )

    total = query.count()

    if sort_by == SortByEnum.PROFIT_DESC:
        query = query.order_by(desc(Deal.net_profit_eur), desc(Deal.score))
    elif sort_by == SortByEnum.ROI_DESC:
        query = query.order_by(desc(Deal.roi_percent), desc(Deal.net_profit_eur))
    elif sort_by == SortByEnum.PRICE_ASC:
        query = query.order_by(Deal.total_cost_eur.asc(), desc(Deal.score))
    elif sort_by == SortByEnum.NEWEST:
        query = query.order_by(desc(Deal.detected_at))
    else:
        query = query.order_by(desc(Deal.score), desc(Deal.net_profit_eur))

    rows = query.offset(offset).limit(limit).all()

    return DealsListResponse(
        total=total,
        last_scan_at=scanner_manager.last_scan_at,
        items=[DealResponse.model_validate(row) for row in rows],
    )


@app.get(
    "/api/deals/{deal_id}",
    response_model=DealResponse,
    dependencies=[Depends(verify_api_key)],
    tags=["Radar"],
)
def get_deal_detail(deal_id: int, db: Session = Depends(get_db)) -> DealResponse:
    deal = db.query(Deal).filter(Deal.id == deal_id).first()
    if not deal:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Oportunidade #{deal_id} não encontrada.",
        )
    return DealResponse.model_validate(deal)


@app.post(
    "/api/scan/trigger",
    response_model=ScanTriggerResponse,
    status_code=status.HTTP_202_ACCEPTED,
    dependencies=[Depends(verify_api_key)],
    tags=["Radar"],
)
async def trigger_scan() -> ScanTriggerResponse:
    started, already_running = scanner_manager.trigger_scan_async()
    msg = (
        "Já existe uma varredura do Radar em curso."
        if already_running
        else "Varredura do Radar iniciada em segundo plano."
    )
    return ScanTriggerResponse(
        started=started,
        already_running=already_running,
        message=msg,
        triggered_at=datetime.now(timezone.utc),
    )


@app.post(
    "/api/analyze",
    response_model=AnalyzeResponse,
    dependencies=[Depends(verify_api_key)],
    tags=["Scanner Manual"],
)
async def analyze_manual_product(payload: AnalyzeRequest) -> AnalyzeResponse:
    normalized = await normalize_product_title(payload.query_or_url)
    kk_validator = KuantoKustaValidator()
    olx_validator = OlxValidator()

    kk_result, olx_result = await asyncio.gather(
        kk_validator.search_min_price(normalized.normalized_model),
        olx_validator.search_market(
            normalized.normalized_model,
            reference_buy_price=payload.buy_price + payload.shipping_cost,
        ),
    )

    warnings: List[str] = []
    if kk_result.error:
        warnings.append(f"KuantoKusta: {kk_result.error}")
    if olx_result.error:
        warnings.append(f"OLX.pt: {olx_result.error}")

    scoring = evaluate_deal(
        buy_price_eur=payload.buy_price,
        shipping_cost_eur=payload.shipping_cost,
        origin=payload.origin,
        pt_store_min_price_eur=kk_result.min_price_eur,
        olx_median_price_eur=olx_result.median_price_eur,
        olx_competitors_count=olx_result.competitors_count,
    )

    return AnalyzeResponse(
        input_query=payload.query_or_url,
        normalized_model=normalized.normalized_model,
        brand=normalized.brand,
        category=normalized.category,
        origin=payload.origin,
        buy_price_eur=round(payload.buy_price, 2),
        shipping_cost_eur=round(payload.shipping_cost, 2),
        total_cost_eur=scoring.total_cost_eur,
        pt_store_min_price_eur=kk_result.min_price_eur,
        pt_store_name=kk_result.store_name,
        kuantokusta_url=kk_result.search_url,
        olx_median_price_eur=olx_result.median_price_eur,
        olx_min_valid_price_eur=olx_result.min_valid_price_eur,
        olx_competitors_count=olx_result.competitors_count,
        olx_search_url=olx_result.search_url,
        olx_sample_prices=olx_result.sample_prices,
        saturation_level=scoring.saturation_level,
        quick_sale_price_eur=scoring.quick_sale_price_eur,
        negotiation_buffer_eur=scoring.negotiation_buffer_eur,
        net_profit_eur=scoring.net_profit_eur,
        roi_percent=scoring.roi_percent,
        pt_price_ratio=scoring.pt_price_ratio,
        score=scoring.score,
        signal=scoring.signal,
        decision_reason=scoring.decision_reason,
        warnings=warnings,
        analyzed_at=datetime.now(timezone.utc),
    )


@app.post(
    "/api/generate-ad",
    response_model=GenerateAdResponse,
    dependencies=[Depends(verify_api_key)],
    tags=["Anúncios PT-PT"],
)
async def generate_ad_endpoint(payload: GenerateAdRequest) -> GenerateAdResponse:
    return await generate_pt_ad(payload)


@app.get(
    "/api/alerts/latest",
    response_model=LatestAlertsResponse,
    dependencies=[Depends(verify_api_key)],
    tags=["Alertas"],
)
def get_latest_alerts(
    since_timestamp: Optional[str] = Query(
        default=None,
        description="Timestamp ISO-8601 UTC da última consulta do WorkManager.",
    ),
    max_budget: float = Query(default=150.0, gt=0.0, le=50000.0),
    min_profit: float = Query(default=25.0, ge=0.0, le=50000.0),
    eu_only: bool = Query(default=True),
    db: Session = Depends(get_db),
) -> LatestAlertsResponse:
    now = datetime.now(timezone.utc)
    if since_timestamp:
        try:
            cleaned_ts = since_timestamp.strip().replace("Z", "+00:00")
            since_dt = datetime.fromisoformat(cleaned_ts)
            if since_dt.tzinfo is None:
                since_dt = since_dt.replace(tzinfo=timezone.utc)
        except ValueError as exc:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Parâmetro since_timestamp inválido. Usa formato ISO-8601 UTC.",
            ) from exc
    else:
        since_dt = now - timedelta(hours=2)

    query = db.query(Deal).filter(
        Deal.is_active.is_(True),
        Deal.signal == SignalEnum.GREEN.value,
        Deal.detected_at > since_dt,
        Deal.total_cost_eur <= max_budget,
        Deal.net_profit_eur >= min_profit,
    )

    if eu_only:
        query = query.filter(Deal.origin.in_([OriginEnum.UE.value, OriginEnum.PT_LOCAL.value]))

    rows = query.order_by(desc(Deal.score), desc(Deal.net_profit_eur)).limit(10).all()

    return LatestAlertsResponse(
        server_time=now,
        count=len(rows),
        alerts=[AlertDealItem.model_validate(row) for row in rows],
    )
