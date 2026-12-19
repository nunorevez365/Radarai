# /backend/validators/kuantokusta.py
import asyncio
import json
import logging
import re
from dataclasses import dataclass
from typing import List, Optional
from urllib.parse import quote_plus

import httpx
from bs4 import BeautifulSoup

from config import get_settings

logger = logging.getLogger("radarflip.validator.kuantokusta")

BROWSER_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    ),
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "pt-PT,pt;q=0.9,en;q=0.7",
    "Referer": "https://www.kuantokusta.pt/",
}

EUR_PRICE_RE = re.compile(r"(\d{1,4}(?:\.\d{3})*(?:[.,]\d{2}))\s*€")


@dataclass(frozen=True)
class KuantoKustaResult:
    min_price_eur: Optional[float]
    store_name: Optional[str]
    search_url: str
    error: Optional[str] = None


def _clean_price(raw: str) -> Optional[float]:
    text = raw.strip().replace("€", "").replace("\xa0", "").replace(" ", "")
    if "," in text and "." in text:
        text = text.replace(".", "").replace(",", ".")
    elif "," in text:
        text = text.replace(",", ".")
    try:
        val = float(text)
        if 3.0 <= val <= 15000.0:
            return round(val, 2)
    except ValueError:
        return None
    return None


def _extract_prices_from_json_ld(soup: BeautifulSoup) -> List[tuple[float, Optional[str]]]:
    found: List[tuple[float, Optional[str]]] = []
    for script in soup.find_all("script", attrs={"type": "application/ld+json"}):
        raw_json = script.string or script.get_text()
        if not raw_json:
            continue
        try:
            data = json.loads(raw_json)
        except json.JSONDecodeError:
            continue

        items = data if isinstance(data, list) else [data]
        for node in items:
            if not isinstance(node, dict):
                continue
            item_list = node.get("itemListElement")
            if isinstance(item_list, list):
                for entry in item_list:
                    product = entry.get("item") if isinstance(entry, dict) else None
                    if not isinstance(product, dict):
                        continue
                    offers = product.get("offers")
                    if isinstance(offers, dict):
                        low = offers.get("lowPrice") or offers.get("price")
                        seller = offers.get("seller", {})
                        seller_name = seller.get("name") if isinstance(seller, dict) else None
                        if low is not None:
                            parsed = _clean_price(str(low))
                            if parsed is not None:
                                found.append((parsed, seller_name))
            offers = node.get("offers")
            if isinstance(offers, dict):
                low = offers.get("lowPrice") or offers.get("price")
                if low is not None:
                    parsed = _clean_price(str(low))
                    if parsed is not None:
                        found.append((parsed, None))
    return found


def _extract_prices_from_next_data(soup: BeautifulSoup) -> List[tuple[float, Optional[str]]]:
    found: List[tuple[float, Optional[str]]] = []
    next_script = soup.find("script", id="__NEXT_DATA__")
    if not next_script or not next_script.string:
        return found

    try:
        payload = json.loads(next_script.string)
    except json.JSONDecodeError:
        return found

    def _walk(obj: object) -> None:
        if isinstance(obj, dict):
            price_val = obj.get("priceMin") or obj.get("minPrice") or obj.get("price")
            if isinstance(price_val, (int, float)) and 3.0 <= float(price_val) <= 15000.0:
                store = obj.get("storeName") or obj.get("merchantName")
                found.append((round(float(price_val), 2), str(store) if store else None))
            for v in obj.values():
                _walk(v)
        elif isinstance(obj, list):
            for elem in obj[:40]:
                _walk(elem)

    _walk(payload)
    return found


def _filter_obvious_accessory_prices(prices: List[tuple[float, Optional[str]]]) -> List[tuple[float, Optional[str]]]:
    if len(prices) < 4:
        return prices
    sorted_vals = sorted(p[0] for p in prices)
    median_val = sorted_vals[len(sorted_vals) // 2]
    # Rejeita acessórios/capas muito abaixo da mediana do catálogo PT (< 30% da mediana)
    filtered = [entry for entry in prices if entry[0] >= median_val * 0.30]
    return filtered or prices


class KuantoKustaValidator:
    """
    Validador real contra KuantoKusta.pt (Worten, PCDiga, Radio Popular, Norauto, etc.).
    Obtém o menor preço real em lojas portuguesas e devolve o link direto de confirmação.
    """

    def __init__(self) -> None:
        self.settings = get_settings()

    async def search_min_price(self, query: str) -> KuantoKustaResult:
        clean_query = " ".join(query.strip().split())
        search_url = f"https://www.kuantokusta.pt/search?q={quote_plus(clean_query)}"

        if len(clean_query) < 2:
            return KuantoKustaResult(
                min_price_eur=None,
                store_name=None,
                search_url=search_url,
                error="Termo de pesquisa demasiado curto.",
            )

        html: Optional[str] = None
        last_error: Optional[str] = None

        async with httpx.AsyncClient(
            headers=BROWSER_HEADERS,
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
            logger.warning("KuantoKusta sem resposta para '%s' (%s)", clean_query, last_error)
            return KuantoKustaResult(
                min_price_eur=None,
                store_name=None,
                search_url=search_url,
                error=f"Não foi possível consultar KuantoKusta.pt ({last_error or 'erro de rede'}).",
            )

        soup = BeautifulSoup(html, "lxml")
        extracted = _extract_prices_from_next_data(soup)
        if not extracted:
            extracted = _extract_prices_from_json_ld(soup)

        if not extracted:
            # Fallback HTML nos primeiros blocos de resultados
            price_nodes = soup.select("[data-testid*='price'], [class*='price'], [class*='Price']")
            for node in price_nodes[:25]:
                m = EUR_PRICE_RE.search(node.get_text(" ", strip=True))
                if m:
                    parsed = _clean_price(m.group(1))
                    if parsed is not None:
                        extracted.append((parsed, None))

        if not extracted:
            return KuantoKustaResult(
                min_price_eur=None,
                store_name=None,
                search_url=search_url,
                error="Sem resultados com preço detetado no KuantoKusta.pt.",
            )

        valid_entries = _filter_obvious_accessory_prices(extracted)
        valid_entries.sort(key=lambda item: item[0])
        min_price, store_name = valid_entries[0]

        return KuantoKustaResult(
            min_price_eur=min_price,
            store_name=store_name or "Lojas PT (KuantoKusta)",
            search_url=search_url,
            error=None,
        )
