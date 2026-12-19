# /backend/connectors/aliexpress.py
import asyncio
import hashlib
import hmac
import logging
import time
from typing import Dict, List, Optional

import httpx

from config import get_settings
from connectors.chollometro import RawDealCandidate
from schemas import OriginEnum

logger = logging.getLogger("radarflip.connector.aliexpress")

ALIEXPRESS_API_GATEWAY = "https://api-sg.aliexpress.com/sync"

LOW_CAPITAL_SEARCH_SEEDS = [
    ("mini air duster cordless", "TECH"),
    ("dashcam 4k wifi car", "AUTO"),
    ("car jump starter powerbank", "AUTO"),
    ("wireless carplay adapter", "AUTO"),
    ("cordless rotary tool kit", "TOOLS"),
    ("laser level self leveling", "TOOLS"),
    ("portable espresso maker", "HOME"),
    ("bluetooth speaker waterproof", "TECH"),
]


class AliExpressConnector:
    """
    Conector oficial estruturado para a AliExpress Affiliate / Dropshipping Open Platform API.
    Aplica filtros estritos para revenda em Portugal com baixo capital:
      - Envio da União Europeia (ES / EU warehouse / Choice)
      - Classificação >= 4.6 (92%+)
      - Custo total estritamente < 150€ (regra IOSS sem retenção alfandegária)
    Se as chaves ALIEXPRESS_APP_KEY / ALIEXPRESS_APP_SECRET não estiverem configuradas no .env,
    fica inativo de forma limpa sem erro nem crash.
    """

    def __init__(self) -> None:
        self.settings = get_settings()

    @property
    def is_configured(self) -> bool:
        return self.settings.aliexpress_enabled

    def _sign_request(self, params: Dict[str, str]) -> str:
        sorted_items = sorted(params.items(), key=lambda kv: kv[0])
        concatenated = "".join(f"{k}{v}" for k, v in sorted_items)
        digest = hmac.new(
            self.settings.aliexpress_app_secret.encode("utf-8"),
            concatenated.encode("utf-8"),
            hashlib.sha256,
        ).hexdigest()
        return digest.upper()

    async def _query_keyword(
        self,
        client: httpx.AsyncClient,
        keyword: str,
        max_price: float,
    ) -> List[dict]:
        timestamp = str(int(time.time() * 1000))
        params: Dict[str, str] = {
            "app_key": self.settings.aliexpress_app_key,
            "method": "aliexpress.affiliate.product.query",
            "sign_method": "sha256",
            "timestamp": timestamp,
            "keywords": keyword,
            "target_currency": "EUR",
            "target_language": "PT",
            "ship_to_country": "PT",
            "sort": "LAST_VOLUME_DESC",
            "min_sale_price": "800",  # cêntimos (8,00€)
            "max_sale_price": str(int(min(max_price, 149.0) * 100)),
            "page_size": "15",
            "page_no": "1",
        }
        if self.settings.aliexpress_tracking_id:
            params["tracking_id"] = self.settings.aliexpress_tracking_id

        params["sign"] = self._sign_request(params)

        for attempt in range(1, 3):
            try:
                resp = await client.get(ALIEXPRESS_API_GATEWAY, params=params)
                if resp.status_code == 200:
                    payload = resp.json()
                    products = (
                        payload.get("aliexpress_affiliate_product_query_response", {})
                        .get("resp_result", {})
                        .get("result", {})
                        .get("products", {})
                        .get("product", [])
                    )
                    return products if isinstance(products, list) else []
                await asyncio.sleep(attempt * 1.5)
            except (httpx.TimeoutException, httpx.HTTPError, ValueError) as exc:
                logger.warning("AliExpress API tentativa %d falhada (%s): %s", attempt, keyword, exc)
                await asyncio.sleep(attempt * 1.5)
        return []

    async def fetch_deals(self, max_buy_price: Optional[float] = None, max_items: int = 20) -> List[RawDealCandidate]:
        if not self.is_configured:
            logger.info("Conector AliExpress UE inativo (chaves não configuradas no .env).")
            return []

        # Limite rigoroso IOSS < 150€
        budget_cap = min(max_buy_price or self.settings.scan_max_buy_price_eur, 149.0)
        candidates: List[RawDealCandidate] = []
        seen_ids: set[str] = set()

        async with httpx.AsyncClient(timeout=self.settings.http_timeout_seconds) as client:
            for keyword, category_hint in LOW_CAPITAL_SEARCH_SEEDS:
                if len(candidates) >= max_items:
                    break

                raw_products = await self._query_keyword(client, keyword, budget_cap)
                for item in raw_products:
                    if len(candidates) >= max_items:
                        break

                    prod_id = str(item.get("product_id", "")).strip()
                    title = str(item.get("product_title", "")).strip()
                    promo_url = str(item.get("promotion_link") or item.get("product_detail_url") or "").strip()
                    if not prod_id or not title or not promo_url:
                        continue

                    ext_id = f"ali-{prod_id}"
                    if ext_id in seen_ids:
                        continue

                    # Filtrar classificação >= 4.6 (evaluate_rate >= 92%)
                    eval_raw = str(item.get("evaluate_rate", "0")).replace("%", "").strip()
                    try:
                        eval_pct = float(eval_raw)
                    except ValueError:
                        eval_pct = 0.0
                    if eval_pct < 92.0:
                        continue

                    try:
                        sale_price = round(float(item.get("target_sale_price", 0)), 2)
                        orig_price_raw = item.get("target_original_price")
                        orig_price = round(float(orig_price_raw), 2) if orig_price_raw else None
                    except (TypeError, ValueError):
                        continue

                    if sale_price <= 5.0 or sale_price >= 150.0 or sale_price > budget_cap:
                        continue

                    # Detetar armazém UE / ES vs Choice IOSS
                    ship_from = str(item.get("ship_from_country", "")).upper()
                    is_eu_warehouse = ship_from in {"ES", "PT", "FR", "DE", "IT", "PL", "CZ", "BE", "NL"}
                    origin = OriginEnum.UE if is_eu_warehouse else OriginEnum.CHINA_IOSS
                    store_label = f"AliExpress Armazém {ship_from}" if is_eu_warehouse else "AliExpress Choice (IOSS)"

                    seen_ids.add(ext_id)
                    candidates.append(
                        RawDealCandidate(
                            external_id=ext_id,
                            title=title[:480],
                            buy_price_eur=sale_price,
                            previous_price_eur=orig_price if (orig_price and orig_price > sale_price) else None,
                            shipping_cost_eur=0.0,
                            source_url=promo_url,
                            image_url=item.get("product_main_image_url"),
                            store_name=store_label,
                            source_connector="aliexpress",
                            origin=origin,
                            category_hint=category_hint,
                        )
                    )

                await asyncio.sleep(self.settings.scraper_min_delay_seconds)

        logger.info("AliExpress UE/Choice recolheu %d candidatos reais (<150€ IOSS).", len(candidates))
        return candidates
