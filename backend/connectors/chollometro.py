# /backend/connectors/chollometro.py
import asyncio
import hashlib
import logging
import re
from dataclasses import dataclass
from typing import List, Optional
from urllib.parse import urlparse

import feedparser
import httpx
from bs4 import BeautifulSoup

from config import get_settings
from schemas import OriginEnum

logger = logging.getLogger("radarflip.connector.chollometro")

CHOLLOMETRO_FEEDS = [
    ("https://www.chollometro.com/rss/grupo/tecnologia", "TECH"),
    ("https://www.chollometro.com/rss/grupo/hogar", "HOME"),
    ("https://www.chollometro.com/rss/grupo/bricolaje-y-herramientas", "TOOLS"),
    ("https://www.chollometro.com/rss/grupo/motor-y-accesorios", "AUTO"),
    ("https://www.chollometro.com/rss/nuevos", "OTHER"),
]

REALISTIC_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    ),
    "Accept": "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8",
    "Accept-Language": "pt-PT,pt;q=0.9,es-ES;q=0.8,en;q=0.7",
    "Cache-Control": "no-cache",
}

EU_PREFERRED_STORES = {
    "amazon",
    "amazon.es",
    "amazon segunda mano",
    "pccomponentes",
    "mediamarkt",
    "miravia",
    "carrefour",
    "leroy merlin",
    "lidl",
    "decathlon",
    "el corte inglés",
    "fnac",
    "worten",
    "aliexpress plaza",
}

PRICE_REGEX = re.compile(r"(?<!\d)(\d{1,4}(?:[.,]\d{1,2})?)\s*€")
PREV_PRICE_REGEX = re.compile(r"(?:antes|pvp|desde)\s*:?\s*(\d{1,4}(?:[.,]\d{1,2})?)\s*€", re.IGNORECASE)


@dataclass(frozen=True)
class RawDealCandidate:
    external_id: str
    title: str
    buy_price_eur: float
    previous_price_eur: Optional[float]
    shipping_cost_eur: float
    source_url: str
    image_url: Optional[str]
    store_name: str
    source_connector: str
    origin: OriginEnum
    category_hint: str


def _parse_eur_float(raw: str) -> Optional[float]:
    cleaned = raw.strip().replace(".", "").replace(",", ".") if ("," in raw and "." in raw) else raw.strip().replace(",", ".")
    try:
        value = float(cleaned)
        if 1.0 <= value <= 5000.0:
            return round(value, 2)
    except ValueError:
        return None
    return None


def _extract_prices_from_text(title: str, summary_html: str) -> tuple[Optional[float], Optional[float]]:
    plain_summary = BeautifulSoup(summary_html or "", "lxml").get_text(" ", strip=True)
    combined = f"{title} {plain_summary}"

    matches = [_parse_eur_float(m.group(1)) for m in PRICE_REGEX.finditer(combined)]
    valid_prices = [p for p in matches if p is not None]

    prev_match = PREV_PRICE_REGEX.search(combined)
    prev_price = _parse_eur_float(prev_match.group(1)) if prev_match else None

    if not valid_prices:
        return None, prev_price

    buy_price = valid_prices[0]
    if prev_price is None and len(valid_prices) >= 2:
        higher = [p for p in valid_prices[1:] if p > buy_price]
        if higher:
            prev_price = max(higher)

    return buy_price, prev_price


def _extract_image_url(entry: dict, summary_html: str) -> Optional[str]:
    media_content = entry.get("media_content") or []
    for item in media_content:
        url = item.get("url")
        if url and str(url).startswith(("http://", "https://")):
            return str(url)

    media_thumb = entry.get("media_thumbnail") or []
    for item in media_thumb:
        url = item.get("url")
        if url and str(url).startswith(("http://", "https://")):
            return str(url)

    if summary_html:
        soup = BeautifulSoup(summary_html, "lxml")
        img = soup.find("img")
        if img and img.get("src") and str(img["src"]).startswith(("http://", "https://")):
            return str(img["src"])
    return None


def _detect_store_and_origin(title: str, summary_html: str, entry: dict) -> tuple[str, OriginEnum]:
    merchant_raw = ""
    if "pepper_merchant" in entry:
        merchant_data = entry.get("pepper_merchant")
        if isinstance(merchant_data, dict):
            merchant_raw = str(merchant_data.get("name", "")).strip()
        elif isinstance(merchant_data, str):
            merchant_raw = merchant_data.strip()

    haystack = f"{merchant_raw} {title} {summary_html}".lower()

    if "amazon segunda mano" in haystack or "warehouse" in haystack:
        return "Amazon Segunda Mão (ES)", OriginEnum.UE
    if "amazon" in haystack:
        return "Amazon.es", OriginEnum.UE
    if "pccomponentes" in haystack:
        return "PcComponentes (ES)", OriginEnum.UE
    if "miravia" in haystack:
        return "Miravia (ES)", OriginEnum.UE
    if "mediamarkt" in haystack:
        return "MediaMarkt (ES)", OriginEnum.UE
    if "lidl" in haystack:
        return "Lidl (UE)", OriginEnum.UE
    if "aliexpress plaza" in haystack or "envío desde españa" in haystack or "desde espana" in haystack:
        return "AliExpress Plaza (ES)", OriginEnum.UE
    if "aliexpress" in haystack:
        return "AliExpress Choice", OriginEnum.CHINA_IOSS

    store_name = merchant_raw or "Loja UE (Chollometro)"
    origin = OriginEnum.UE
    if any(k in store_name.lower() for k in ("banggood", "temu", "shein", "dhgate")):
        origin = OriginEnum.CHINA_IOSS
    return store_name, origin


class ChollometroConnector:
    """
    Conector real de ofertas UE/Espanha via feeds RSS do Chollometro
    (foco em Amazon.es, Amazon Segunda Mão e lojas UE com entrega rápida em Portugal).
    Inclui timeouts, retries com backoff exponencial e rate limiting entre feeds.
    """

    def __init__(self) -> None:
        self.settings = get_settings()

    async def _fetch_feed_xml(self, client: httpx.AsyncClient, url: str) -> Optional[str]:
        for attempt in range(1, 4):
            try:
                response = await client.get(url)
                if response.status_code == 200 and response.text:
                    return response.text
                if response.status_code in (429, 500, 502, 503, 504):
                    await asyncio.sleep(attempt * 1.5)
                    continue
                logger.warning("Chollometro devolveu HTTP %s para %s", response.status_code, url)
                return None
            except (httpx.TimeoutException, httpx.HTTPError) as exc:
                logger.warning("Tentativa %d falhada em %s: %s", attempt, url, exc)
                await asyncio.sleep(attempt * 1.5)
        return None

    async def fetch_deals(self, max_buy_price: Optional[float] = None, max_items: int = 35) -> List[RawDealCandidate]:
        budget_cap = max_buy_price or self.settings.scan_max_buy_price_eur
        candidates: List[RawDealCandidate] = []
        seen_ids: set[str] = set()

        async with httpx.AsyncClient(
            headers=REALISTIC_HEADERS,
            timeout=self.settings.http_timeout_seconds,
            follow_redirects=True,
        ) as client:
            for feed_url, category_hint in CHOLLOMETRO_FEEDS:
                xml_body = await self._fetch_feed_xml(client, feed_url)
                if not xml_body:
                    continue

                parsed = feedparser.parse(xml_body)
                for entry in parsed.entries:
                    if len(candidates) >= max_items:
                        break

                    title = str(entry.get("title", "")).strip()
                    link = str(entry.get("link", "")).strip()
                    if not title or not link or urlparse(link).scheme not in ("http", "https"):
                        continue

                    summary_html = str(entry.get("summary", "") or entry.get("description", ""))
                    raw_id = str(entry.get("id", "") or link)
                    ext_id = "chollo-" + hashlib.sha1(raw_id.encode("utf-8")).hexdigest()[:16]
                    if ext_id in seen_ids:
                        continue

                    # Preço direto da tag pepper:merchant (quando presente) ou regex do texto
                    buy_price: Optional[float] = None
                    if "pepper_merchant" in entry and isinstance(entry.get("pepper_merchant"), dict):
                        p_raw = entry["pepper_merchant"].get("price")
                        if p_raw:
                            buy_price = _parse_eur_float(str(p_raw).replace("€", ""))

                    parsed_buy, prev_price = _extract_prices_from_text(title, summary_html)
                    buy_price = buy_price or parsed_buy
                    if buy_price is None or buy_price <= 3.0 or buy_price > budget_cap:
                        continue

                    store_name, origin = _detect_store_and_origin(title, summary_html, entry)
                    # Estimativa conservadora de portes para Portugal (Amazon.es >=29€ costuma ser grátis)
                    shipping_cost = 0.0 if ("amazon" in store_name.lower() and buy_price >= 29.0) else 3.99
                    if "envío gratis" in f"{title} {summary_html}".lower() or "portes grátis" in f"{title} {summary_html}".lower():
                        shipping_cost = 0.0

                    if buy_price + shipping_cost > budget_cap:
                        continue

                    image_url = _extract_image_url(entry, summary_html)
                    seen_ids.add(ext_id)
                    candidates.append(
                        RawDealCandidate(
                            external_id=ext_id,
                            title=title[:480],
                            buy_price_eur=buy_price,
                            previous_price_eur=prev_price,
                            shipping_cost_eur=shipping_cost,
                            source_url=link,
                            image_url=image_url,
                            store_name=store_name,
                            source_connector="chollometro",
                            origin=origin,
                            category_hint=category_hint,
                        )
                    )

                await asyncio.sleep(self.settings.scraper_min_delay_seconds)

        logger.info("Chollometro recolheu %d candidatos reais até %.2f€.", len(candidates), budget_cap)
        return candidates
