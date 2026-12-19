# /backend/engine/normalizer.py
import json
import logging
import re
from dataclasses import dataclass
from urllib.parse import unquote, urlparse

import httpx

from config import get_settings
from schemas import CategoryEnum

logger = logging.getLogger(__name__)

KNOWN_BRANDS = [
    "Apple", "Samsung", "Sony", "JBL", "Bose", "Marshall", "Anker", "Soundcore",
    "Xiaomi", "Redmi", "POCO", "OnePlus", "Google", "Motorola", "Realme", "Garmin",
    "Logitech", "Razer", "SteelSeries", "Corsair", "HyperX", "TP-Link", "ASUS", "Lenovo",
    "HP", "Dell", "Acer", "MSI", "SanDisk", "Crucial", "Kingston", "WD", "Seagate",
    "Nintendo", "PlayStation", "Xbox", "Meta", "GoPro", "DJI", "Insta360", "Kindle",
    "Makita", "Bosch", "DeWalt", "Milwaukee", "Einhell", "Metabo", "Stanley", "Black+Decker",
    "Dremel", "Karcher", "Kärcher", "Parkside", "Ryobi", "Worx", "Hikoki",
    "Bissell", "Dyson", "Shark", "Rowenta", "Philips", "Braun", "Oral-B", "Cecotec",
    "DeLonghi", "De'Longhi", "Nespresso", "Krups", "Ninja", "Cosori", "Tefal", "Moulinex",
    "Roomba", "iRobot", "Roborock", "Dreame", "Eufy", "Tapo", "Reolink", "Ring",
    "NOCO", "70mai", "Viofo", "Osram", "Michelin", "Thule", "Carlinkit", "Ottocast", "OBDeleven",
]

NOISE_PATTERNS = [
    r"\b(?:chollo|oferta|ofert[aá]o|preciazo|m[ií]nimo hist[oó]rico|descuento|cup[oó]n|c[oó]digo|rebaja|flash|promo|promoci[oó]n)\b",
    r"\b(?:env[ií]o gratis|portes gr[aá]tis|prime|amazon|aliexpress|choice|worten|pccomponentes|mediamarkt|miravia|carrefour|lidl)\b",
    r"\b(?:desde|por s[oó]lo|solo|ahora|antes|pvp|ahorra|ahorro|iva incluido|garant[ií]a|oficial|original|esp[aá]ña|portugal)\b",
    r"\b\d+(?:[.,]\d+)?\s*(?:€|eur|euros|%)\b",
    r"\[[^\]]*\]",
    r"\([^\)]*(?:cup[oó]n|c[oó]digo|prime|env[ií]o|oferta|descuento|€|%)[^\)]*\)",
]

CATEGORY_KEYWORDS = {
    CategoryEnum.TOOLS: [
        "makita", "dewalt", "milwaukee", "bosch", "einhell", "metabo", "dremel", "ryobi",
        "berbequim", "aparafusadora", "rebarbadora", "serra", "taladro", "amoladora",
        "chave de impacto", "atornillador", "multímetro", "laser", "compressor", "karcher", "kärcher",
        "hidrolavadora", "lavadora de alta pressão", "martelo perfurador", "ferramenta",
    ],
    CategoryEnum.AUTO: [
        "noco", "70mai", "viofo", "osram", "carlinkit", "ottocast", "obdeleven", "obd2",
        "dashcam", "arrancador", "booster", "carplay", "android auto", "compresor coche",
        "pneu", "carro", "coche", "auto", "moto", "intercomunicador", "câmara automóvel",
    ],
    CategoryEnum.HOME: [
        "bissell", "dyson", "shark", "rowenta", "philips", "braun", "oral-b", "cecotec",
        "delonghi", "de'longhi", "nespresso", "krups", "ninja", "cosori", "tefal", "moulinex",
        "roborock", "dreame", "irobot", "roomba", "aspirador", "airfryer", "fritadeira",
        "cafeteira", "máquina de café", "barbeador", "escova elétrica", "purificador", "desumidificador",
    ],
    CategoryEnum.TECH: [
        "apple", "samsung", "sony", "jbl", "bose", "marshall", "anker", "soundcore",
        "xiaomi", "redmi", "poco", "garmin", "logitech", "razer", "corsair", "tp-link",
        "asus", "lenovo", "sandisk", "crucial", "kingston", "nintendo", "playstation",
        "xbox", "gopro", "dji", "insta360", "kindle", "tapo", "reolink", "auriculares",
        "auscultadores", "headphones", "earbuds", "colunas", "altavoz", "smartwatch",
        "tablet", "monitor", "ssd", "router", "webcam", "rato", "teclado", "powerbank",
    ],
}


@dataclass(frozen=True)
class NormalizedProduct:
    normalized_model: str
    brand: str
    category: CategoryEnum
    extracted_from_url: bool = False


def extract_query_from_url_if_needed(raw_input: str) -> tuple[str, bool]:
    text = raw_input.strip()
    if not re.match(r"^https?://", text, flags=re.IGNORECASE):
        return text, False

    parsed = urlparse(text)
    path = unquote(parsed.path or "")
    segments = [seg for seg in path.split("/") if seg and not seg.isdigit()]

    # Ignora segmentos técnicos comuns de URLs de lojas (dp, gp, item, ofertas, product)
    ignored = {"dp", "gp", "product", "item", "ofertas", "chollos", "p", "pt", "es", "s", "ref"}
    meaningful = [seg for seg in segments if seg.lower() not in ignored and len(seg) > 3]

    if meaningful:
        best = max(meaningful, key=len)
        best = re.sub(r"\.html?$", "", best, flags=re.IGNORECASE)
        best = re.sub(r"[-_]+", " ", best)
        best = re.sub(r"\b\d{6,}\b", " ", best)
        cleaned = re.sub(r"\s+", " ", best).strip()
        if len(cleaned) >= 4:
            return cleaned, True

    return text, True


def infer_category(text: str, brand: str = "") -> CategoryEnum:
    haystack = f"{brand} {text}".lower()
    for category, keywords in CATEGORY_KEYWORDS.items():
        if any(kw in haystack for kw in keywords):
            return category
    return CategoryEnum.OTHER


def detect_brand(text: str) -> str:
    lowered = text.lower()
    for brand in KNOWN_BRANDS:
        pattern = r"\b" + re.escape(brand.lower()) + r"\b"
        if re.search(pattern, lowered):
            return brand
    return ""


def _heuristic_normalize(raw_title: str) -> NormalizedProduct:
    extracted, from_url = extract_query_from_url_if_needed(raw_title)
    cleaned = extracted

    for pattern in NOISE_PATTERNS:
        cleaned = re.sub(pattern, " ", cleaned, flags=re.IGNORECASE)

    # Remove símbolos decorativos mantendo letras, números, +, -, . e /
    cleaned = re.sub(r"[^\w\s\+\-\./À-ÿ]", " ", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()

    brand = detect_brand(cleaned)
    category = infer_category(cleaned, brand)

    tokens = cleaned.split()
    # Se encontrámos marca, privilegiamos a janela a partir da marca (marca + até 5 tokens do modelo)
    if brand:
        brand_lower = brand.lower()
        start_idx = 0
        for idx, tok in enumerate(tokens):
            if brand_lower in tok.lower():
                start_idx = idx
                break
        model_tokens = tokens[start_idx : start_idx + 6]
        normalized_model = " ".join(model_tokens).strip()
    else:
        normalized_model = " ".join(tokens[:6]).strip()

    if len(normalized_model) < 3:
        normalized_model = extracted[:80].strip()

    return NormalizedProduct(
        normalized_model=normalized_model,
        brand=brand,
        category=category,
        extracted_from_url=from_url,
    )


async def normalize_product_title(raw_title: str, allow_ai: bool = True) -> NormalizedProduct:
    """
    Limpa títulos confusos de promoções para extrair 'Marca + Modelo Exato'.
    Usa Google Gemini API se GEMINI_API_KEY estiver configurada no .env,
    com fallback local determinístico 100% gratuito em regex/heurísticas.
    """
    heuristic = _heuristic_normalize(raw_title)
    settings = get_settings()

    if not allow_ai or not settings.gemini_enabled:
        return heuristic

    prompt = (
        "Extrai exatamente a Marca, o Modelo curto pesquisável em lojas portuguesas "
        "(máximo 5 palavras, sem adjetivos promocionais nem preços) e a categoria "
        "(TECH, AUTO, TOOLS, HOME ou OTHER) a partir do seguinte título ou slug de produto.\n"
        f"Entrada: {heuristic.normalized_model if heuristic.extracted_from_url else raw_title[:250]}\n"
        'Responde APENAS em JSON válido com as chaves: {"brand": "", "normalized_model": "", "category": "TECH"}'
    )

    url = (
        f"https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    payload = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": 0.1,
            "responseMimeType": "application/json",
        },
    }

    try:
        async with httpx.AsyncClient(timeout=8.0) as client:
            resp = await client.post(
                url,
                headers={
                    "Content-Type": "application/json",
                    "x-goog-api-key": settings.gemini_api_key,
                },
                json=payload,
            )
            resp.raise_for_status()
            data = resp.json()
            text_out = (
                data.get("candidates", [{}])[0]
                .get("content", {})
                .get("parts", [{}])[0]
                .get("text", "")
            )
            parsed = json.loads(text_out)
            ai_model = str(parsed.get("normalized_model", "")).strip()
            ai_brand = str(parsed.get("brand", "")).strip()
            ai_cat_raw = str(parsed.get("category", "")).strip().upper()
            try:
                ai_category = CategoryEnum(ai_cat_raw)
            except ValueError:
                ai_category = heuristic.category

            if len(ai_model) >= 3:
                return NormalizedProduct(
                    normalized_model=ai_model[:120],
                    brand=ai_brand[:80] or heuristic.brand,
                    category=ai_category,
                    extracted_from_url=heuristic.extracted_from_url,
                )
    except Exception as exc:
        logger.debug("Fallback para normalização local (Gemini indisponível): %s", exc)

    return heuristic
