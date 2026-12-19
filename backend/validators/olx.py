# /backend/validators/olx.py
import asyncio
import json
import logging
import re
import statistics
from dataclasses import dataclass
from typing import List, Optional
from urllib.parse import quote

import httpx
from bs4 import BeautifulSoup

from config import get_settings

logger = logging.getLogger("radarflip.validator.olx")

OLX_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    ),
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "pt-PT,pt;q=0.9,en;q=0.7",
    "Referer": "https://www.olx.pt/",
}

ACCESSORY_BLOCK_WORDS = {
    "capa", "película", "pelicula", "cabo", "carregador", "caixa vazia", "só caixa",
    "so caixa", "manual", "suporte", "peças", "pecas", "avariado", "avaria",
    "para peças", "estrago", "partido", "sem funcionar", "borracha", "almofada", "filtro",
}

PRICE_RE = re.compile(r"(\d{1,4}(?:[\s.]\d{3})*(?:[.,]\d{1,2})?)\s*€")
TOTAL_COUNT_RE = re.compile(r"(?:encontr[aá]mos|existem)\s+(?:mais\s+de\s+)?(\d+)\s+an[uú]ncios?", re.IGNORECASE)


@dataclass(frozen=True)
class OlxResult:
    median_price_eur: Optional[float]
    min_valid_price_eur: Optional[float]
    competitors_count: int
    sample_prices: List[float]
    search_url: str
    error: Optional[str] = None


def _parse_price(raw: str) -> Optional[float]:
    cleaned = raw.strip().replace("€", "").replace("\xa0", "").replace(" ", "")
    if "," in cleaned and "." in cleaned:
        cleaned = cleaned.replace(".", "").replace(",", ".")
    elif "," in cleaned:
        cleaned = cleaned.replace(",", ".")
    try:
        val = float(cleaned)
        if 5.0 <= val <= 15000.0:
            return round(val, 2)
    except ValueError:
        return None
    return None


def _is_accessory_or_broken(title: str) -> bool:
    lowered = title.lower()
    return any(word in lowered for word in ACCESSORY_BLOCK_WORDS)


def _filter_iqr_outliers(prices: List[float], reference_buy_price: float) -> List[float]:
    """
    Remove outliers absurdos (ex.: cabos/capas de 5€ quando o produto custa 80€)
    combinando limiar mínimo relativo ao custo e filtragem estatística IQR/mediana.
    """
    if not prices:
        return []

    # Piso mínimo anti-acessórios (40% do preço de compra, com mínimo de 8€)
    min_floor = max(8.0, reference_buy_price * 0.40) if reference_buy_price > 0 else 8.0
    above_floor = [p for p in prices if p >= min_floor]
    working = sorted(above_floor or prices)

    if len(working) < 4:
        return working

    n = len(working)
    q1 = working[n // 4]
    q3 = working[(3 * n) // 4]
    iqr = max(q3 - q1, 1.0)
    lower_bound = max(min_floor, q1 - 1.5 * iqr)
    upper_bound = q3 + 1.5 * iqr

    filtered = [p for p in working if lower_bound <= p <= upper_bound]
    return filtered or working


def _extract_olx_listings(soup: BeautifulSoup) -> tuple[List[tuple[str, float]], Optional[int]]:
    listings: List[tuple[str, float]] = []
    total_count: Optional[int] = None

    # 1. Tentar contar total de anúncios reportado pelo OLX
    page_text = soup.get_text(" ", strip=True)
    m_count = TOTAL_COUNT_RE.search(page_text)
    if m_count:
        try:
            total_count = int(m_count.group(1))
        except ValueError:
            total_count = None

    # 2. Tentar extrair cartões de anúncio [data-cy="l-card"]
    cards = soup.select("[data-cy='l-card']")
    for card in cards:
        title_el = card.select_one("h6, h4, [data-cy='ad-card-title']")
        price_el = card.select_one("[data-testid='ad-price']")
        title = title_el.get_text(" ", strip=True) if title_el else ""
        price_txt = price_el.get_text(" ", strip=True) if price_el else ""
        m_price = PRICE_RE.search(price_txt)
        if m_price:
            val = _parse_price(m_price.group(1))
            if val is not None:
                listings.append((title, val))

    # 3. Fallback JSON-LD caso a estrutura DOM mude
    if not listings:
        for script in soup.find_all("script", attrs={"type": "application/ld+json"}):
            try:
                data = json.loads(script.string or "")
            except json.JSONDecodeError:
                continue
            nodes = data if isinstance(data, list) else [data]
            for node in nodes:
                if isinstance(node, dict) and isinstance(node.get("offers"), dict):
                    price_raw = node["offers"].get("price")
                    title = str(node.get("name", ""))
                    if price_raw is not None:
                        val = _parse_price(str(price_raw))
                        if val is not None:
                            listings.append((title, val))

    return listings, total_count


class OlxValidator:
    """
    Validador real do mercado secundário OLX.pt.
    Filtra acessórios/avarias e outliers via mediana/IQR, calcula a mediana dos 5
    anúncios válidos mais baratos (preço realista de venda rápida) e mede a saturação.
    """

    def __init__(self) -> None:
        self.settings = get_settings()

    async def search_market(self, query: str, reference_buy_price: float = 0.0) -> OlxResult:
        clean_query = " ".join(query.strip().split())
        slug = quote(clean_query.replace(" ", "-"))
        search_url = f"https://www.olx.pt/ads/q-{slug}/"

        if len(clean_query) < 2:
            return OlxResult(
                median_price_eur=None,
                min_valid_price_eur=None,
                competitors_count=0,
                sample_prices=[],
                search_url=search_url,
                error="Termo de pesquisa demasiado curto.",
            )

        html: Optional[str] = None
        last_error: Optional[str] = None

        async with httpx.AsyncClient(
            headers=OLX_HEADERS,
            timeout=self.settings.http_timeout_seconds,
            follow_redirects=True,
        ) as client:
            for attempt in range(1, 3):
                try:
                    resp = await client.get(search_url)
                    if resp.status_code == 200 and resp.text:
                        html = resp.text
                        break
                    last_error = f"HTTP {resp.status_code}"
                    if resp.status_code in (429, 500, 502, 503, 504):
                        await asyncio.sleep(attempt * 1.5)
                        continue
                    break
                except (httpx.TimeoutException, httpx.HTTPError) as exc:
                    last_error = str(exc)
                    await asyncio.sleep(attempt * 1.2)

        if not html:
            logger.warning("OLX.pt sem resposta para '%s' (%s)", clean_query, last_error)
            return OlxResult(
                median_price_eur=None,
                min_valid_price_eur=None,
                competitors_count=0,
                sample_prices=[],
                search_url=search_url,
                error=f"Não foi possível consultar OLX.pt ({last_error or 'erro de rede'}).",
            )

        soup = BeautifulSoup(html, "lxml")
        raw_listings, reported_total = _extract_olx_listings(soup)

        # Filtrar anúncios de acessórios/avarias pelo título
        non_accessory_prices = [
            price for title, price in raw_listings if not _is_accessory_or_broken(title)
        ]
        if not non_accessory_prices and raw_listings:
            non_accessory_prices = [price for _, price in raw_listings]

        valid_prices = _filter_iqr_outliers(non_accessory_prices, reference_buy_price)
        if not valid_prices:
            return OlxResult(
                median_price_eur=None,
                min_valid_price_eur=None,
                competitors_count=0,
                sample_prices=[],
                search_url=search_url,
                error="Sem anúncios válidos encontrados no OLX.pt.",
            )

        valid_prices.sort()
        top_5_cheapest = valid_prices[:5]
        quick_sale_median = round(float(statistics.median(top_5_cheapest)), 2)
        min_valid = round(valid_prices[0], 2)
        competitors = reported_total if (reported_total is not None and reported_total >= len(valid_prices)) else len(valid_prices)

        return OlxResult(
            median_price_eur=quick_sale_median,
            min_valid_price_eur=min_valid,
            competitors_count=competitors,
            sample_prices=valid_prices[:10],
            search_url=search_url,
            error=None,
        )
