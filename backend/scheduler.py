# /backend/scheduler.py
import asyncio
import logging
from datetime import datetime, timedelta, timezone
from typing import List, Optional

from apscheduler.schedulers.asyncio import AsyncIOScheduler

from config import get_settings
from connectors.aliexpress import AliExpressConnector
from connectors.chollometro import ChollometroConnector, RawDealCandidate
from database import SessionLocal
from engine.normalizer import normalize_product_title
from engine.scoring import evaluate_deal
from models import Deal, ScanRun
from schemas import CategoryEnum, SignalEnum
from validators.kuantokusta import KuantoKustaValidator
from validators.olx import OlxValidator

logger = logging.getLogger("radarflip.scheduler")


class ScannerManager:
    """
    Orquestrador 24/7 com APScheduler:
    1. Recolhe candidatos reais (Chollometro UE + AliExpress UE/Choice se ativo)
    2. Normaliza Marca + Modelo Exato
    3. Valida contra KuantoKusta.pt e OLX.pt com rate limiting responsável
    4. Aplica o Motor Semáforo PT (descarta automaticamente falsos negócios)
    5. Atualiza a base de dados SQLite/MySQL preservando histórico
    """

    def __init__(self) -> None:
        self.settings = get_settings()
        self.scheduler = AsyncIOScheduler(timezone="UTC")
        self._lock = asyncio.Lock()
        self.is_running: bool = False
        self.last_scan_at: Optional[datetime] = None
        self.last_scan_status: str = "IDLE"

    def start(self) -> None:
        if not self.scheduler.running:
            self.scheduler.add_job(
                self.run_scan_cycle,
                trigger="interval",
                minutes=self.settings.scan_interval_minutes,
                id="radarflip_periodic_scan",
                replace_existing=True,
                max_instances=1,
                next_run_time=datetime.now(timezone.utc) + timedelta(seconds=15),
            )
            self.scheduler.start()
            logger.info(
                "APScheduler iniciado (intervalo: %d min, orçamento máx.: %.2f€).",
                self.settings.scan_interval_minutes,
                self.settings.scan_max_buy_price_eur,
            )

    def shutdown(self) -> None:
        if self.scheduler.running:
            self.scheduler.shutdown(wait=False)
            logger.info("APScheduler encerrado.")

    def trigger_scan_async(self) -> tuple[bool, bool]:
        if self.is_running:
            return False, True
        asyncio.create_task(self.run_scan_cycle())
        return True, False

    async def run_scan_cycle(self) -> None:
        if self._lock.locked():
            logger.info("Varredura já em execução; pedido ignorado.")
            return

        async with self._lock:
            self.is_running = True
            self.last_scan_status = "RUNNING"
            started_at = datetime.now(timezone.utc)
            db = SessionLocal()
            scan_run = ScanRun(started_at=started_at, status="RUNNING")
            db.add(scan_run)
            db.commit()
            db.refresh(scan_run)

            try:
                chollo = ChollometroConnector()
                ali = AliExpressConnector()
                kk_validator = KuantoKustaValidator()
                olx_validator = OlxValidator()

                raw_chollo, raw_ali = await asyncio.gather(
                    chollo.fetch_deals(max_buy_price=self.settings.scan_max_buy_price_eur),
                    ali.fetch_deals(max_buy_price=self.settings.scan_max_buy_price_eur),
                )
                candidates: List[RawDealCandidate] = [*raw_chollo, *raw_ali]
                scan_run.raw_items_found = len(candidates)

                evaluated = 0
                green_count = 0
                yellow_count = 0
                red_count = 0

                for item in candidates:
                    try:
                        norm = await normalize_product_title(item.title)
                        kk_res = await kk_validator.search_min_price(norm.normalized_model)
                        await asyncio.sleep(self.settings.scraper_min_delay_seconds)
                        olx_res = await olx_validator.search_market(
                            norm.normalized_model,
                            reference_buy_price=item.buy_price_eur + item.shipping_cost_eur,
                        )
                        await asyncio.sleep(self.settings.scraper_min_delay_seconds)

                        scoring = evaluate_deal(
                            buy_price_eur=item.buy_price_eur,
                            shipping_cost_eur=item.shipping_cost_eur,
                            origin=item.origin,
                            pt_store_min_price_eur=kk_res.min_price_eur,
                            olx_median_price_eur=olx_res.median_price_eur,
                            olx_competitors_count=olx_res.competitors_count,
                        )

                        evaluated += 1
                        if scoring.signal == SignalEnum.GREEN:
                            green_count += 1
                        elif scoring.signal == SignalEnum.YELLOW:
                            yellow_count += 1
                        else:
                            red_count += 1

                        category_value = norm.category.value
                        if norm.category == CategoryEnum.OTHER and item.category_hint in {c.value for c in CategoryEnum}:
                            category_value = item.category_hint

                        existing = db.query(Deal).filter(Deal.external_id == item.external_id).first()
                        now_utc = datetime.now(timezone.utc)

                        if existing:
                            existing.title = item.title
                            existing.normalized_model = norm.normalized_model
                            existing.brand = norm.brand
                            existing.category = category_value
                            existing.store_name = item.store_name
                            existing.source_url = item.source_url
                            existing.image_url = item.image_url
                            existing.origin = item.origin.value
                            existing.buy_price_eur = item.buy_price_eur
                            existing.previous_price_eur = item.previous_price_eur
                            existing.shipping_cost_eur = item.shipping_cost_eur
                            existing.total_cost_eur = scoring.total_cost_eur
                            existing.pt_store_min_price_eur = kk_res.min_price_eur
                            existing.pt_store_name = kk_res.store_name
                            existing.kuantokusta_url = kk_res.search_url
                            existing.olx_median_price_eur = olx_res.median_price_eur
                            existing.olx_min_valid_price_eur = olx_res.min_valid_price_eur
                            existing.olx_competitors_count = olx_res.competitors_count
                            existing.olx_search_url = olx_res.search_url
                            existing.saturation_level = scoring.saturation_level.value
                            existing.quick_sale_price_eur = scoring.quick_sale_price_eur
                            existing.negotiation_buffer_eur = scoring.negotiation_buffer_eur
                            existing.net_profit_eur = scoring.net_profit_eur
                            existing.roi_percent = scoring.roi_percent
                            existing.pt_price_ratio = scoring.pt_price_ratio
                            existing.score = scoring.score
                            existing.signal = scoring.signal.value
                            existing.decision_reason = scoring.decision_reason
                            existing.is_active = scoring.signal != SignalEnum.RED
                            existing.updated_at = now_utc
                        else:
                            new_deal = Deal(
                                external_id=item.external_id,
                                title=item.title,
                                normalized_model=norm.normalized_model,
                                brand=norm.brand,
                                category=category_value,
                                store_name=item.store_name,
                                source_connector=item.source_connector,
                                source_url=item.source_url,
                                image_url=item.image_url,
                                origin=item.origin.value,
                                buy_price_eur=item.buy_price_eur,
                                previous_price_eur=item.previous_price_eur,
                                shipping_cost_eur=item.shipping_cost_eur,
                                total_cost_eur=scoring.total_cost_eur,
                                pt_store_min_price_eur=kk_res.min_price_eur,
                                pt_store_name=kk_res.store_name,
                                kuantokusta_url=kk_res.search_url,
                                olx_median_price_eur=olx_res.median_price_eur,
                                olx_min_valid_price_eur=olx_res.min_valid_price_eur,
                                olx_competitors_count=olx_res.competitors_count,
                                olx_search_url=olx_res.search_url,
                                saturation_level=scoring.saturation_level.value,
                                quick_sale_price_eur=scoring.quick_sale_price_eur,
                                negotiation_buffer_eur=scoring.negotiation_buffer_eur,
                                net_profit_eur=scoring.net_profit_eur,
                                roi_percent=scoring.roi_percent,
                                pt_price_ratio=scoring.pt_price_ratio,
                                score=scoring.score,
                                signal=scoring.signal.value,
                                decision_reason=scoring.decision_reason,
                                is_active=scoring.signal != SignalEnum.RED,
                                detected_at=now_utc,
                                updated_at=now_utc,
                            )
                            db.add(new_deal)

                        db.commit()
                    except Exception as item_exc:
                        db.rollback()
                        logger.warning("Erro ao avaliar '%s': %s", item.title[:60], item_exc)

                # Expirar negócios com mais de 72h sem atualização
                cutoff = datetime.now(timezone.utc) - timedelta(hours=72)
                db.query(Deal).filter(Deal.updated_at < cutoff, Deal.is_active.is_(True)).update(
                    {Deal.is_active: False},
                    synchronize_session=False,
                )

                finished_at = datetime.now(timezone.utc)
                scan_run.finished_at = finished_at
                scan_run.status = "SUCCESS"
                scan_run.deals_evaluated = evaluated
                scan_run.green_found = green_count
                scan_run.yellow_found = yellow_count
                scan_run.red_discarded = red_count
                db.commit()

                self.last_scan_at = finished_at
                self.last_scan_status = "SUCCESS"
                logger.info(
                    "Varredura concluída: %d avaliados | %d GREEN | %d YELLOW | %d RED descartados.",
                    evaluated,
                    green_count,
                    yellow_count,
                    red_count,
                )
            except Exception as exc:
                db.rollback()
                logger.exception("Erro fatal durante ciclo de varredura: %s", exc)
                scan_run.finished_at = datetime.now(timezone.utc)
                scan_run.status = "ERROR"
                scan_run.error_message = str(exc)[:1000]
                db.commit()
                self.last_scan_status = "ERROR"
            finally:
                db.close()
                self.is_running = False


scanner_manager = ScannerManager()
