# /backend/engine/ad_generator.py
import json
import logging
import math
from typing import Optional

import httpx

from config import get_settings
from schemas import GenerateAdRequest, GenerateAdResponse

logger = logging.getLogger(__name__)


def _round_attractive_price(price: float) -> float:
    """Arredonda o preço de publicação com +10% de folga negocial para um valor limpo (múltiplo de 5€ ou inteiro)."""
    with_margin = price * 1.10
    if with_margin >= 50.0:
        return float(int(math.ceil(with_margin / 5.0) * 5))
    return float(int(math.ceil(with_margin)))


def _fmt_eur(value: float) -> str:
    if value.is_integer():
        return f"{int(value)}€"
    return f"{value:.2f}".replace(".", ",") + "€"


def _build_template_ad(req: GenerateAdRequest) -> GenerateAdResponse:
    suggested_list = _round_attractive_price(req.target_sale_price_eur)
    min_acceptable = round(req.target_sale_price_eur, 2)

    product_name = req.normalized_model.strip()
    if req.brand and req.brand.lower() not in product_name.lower():
        product_name = f"{req.brand.strip()} {product_name}"

    condition_clean = req.condition.strip() or "Novo / Selado"
    olx_title = f"{product_name} {condition_clean} | Entrega em Mão / Envio 24h"
    if len(olx_title) > 70:
        olx_title = f"{product_name} {condition_clean} | Envio 24h"
    if len(olx_title) > 70:
        olx_title = olx_title[:67].rstrip() + "..."

    store_ref_line = ""
    if req.pt_store_min_price_eur and req.pt_store_min_price_eur > suggested_list:
        savings = req.pt_store_min_price_eur - suggested_list
        store_ref_line = (
            f"\n💰 Preço atual em loja em Portugal: {_fmt_eur(req.pt_store_min_price_eur)} "
            f"(poupa cerca de {_fmt_eur(savings)}!).\n"
        )

    notes_line = f"\nℹ️ Observações: {req.extra_notes.strip()}\n" if req.extra_notes.strip() else ""

    olx_description = (
        f"Vendo {product_name} em estado {condition_clean.lower()}.\n"
        f"{store_ref_line}"
        f"\n✅ Características principais:\n"
        f"- Artigo original {product_name}, pronto a utilizar.\n"
        f"- Estado: {condition_clean}.\n"
        f"- Negócio sério e transparente — pode testar/verificar na entrega em mão.\n"
        f"{notes_line}"
        f"\n📦 Entrega e Envio:\n"
        f"- {req.location.strip()}.\n"
        f"- Envio rápido em 24h úteis por CTT Expresso / Correio Registado bem acondicionado.\n"
        f"- Pagamento por MB WAY, transferência bancária ou dinheiro na entrega em mão.\n"
        f"\n💬 Preço listado: {_fmt_eur(suggested_list)} (ligeiramente negociável em negócio rápido).\n"
        f"Respondo rapidamente por mensagem OLX. Não tenho interesse em trocas."
    ).strip()

    marketplace_description = (
        f"{product_name} — {condition_clean}\n"
        f"Preço: {_fmt_eur(suggested_list)}\n"
        f"{store_ref_line.strip()}\n"
        f"Artigo disponível para entrega imediata.\n"
        f"📍 {req.location.strip()}\n"
        f"💳 MB WAY ou dinheiro em mão | Envio 24h para todo o país.\n"
        f"{req.extra_notes.strip()}\n"
        f"Envie mensagem privada para combinar. Sem trocas."
    )
    marketplace_description = "\n".join(line for line in marketplace_description.splitlines() if line.strip())

    return GenerateAdResponse(
        olx_title=olx_title,
        olx_description=olx_description,
        marketplace_description=marketplace_description,
        suggested_list_price=suggested_list,
        min_acceptable_price=min_acceptable,
        generated_by="template_pt_pt",
    )


async def generate_pt_ad(req: GenerateAdRequest) -> GenerateAdResponse:
    """
    Gera anúncio de alta conversão em Português de Portugal (PT-PT) pronto a colar
    no OLX e Facebook Marketplace. Usa Gemini API se configurada no .env, com
    fallback instantâneo para templates PT-PT otimizados.
    """
    fallback = _build_template_ad(req)
    settings = get_settings()

    if not settings.gemini_enabled:
        return fallback

    store_context = (
        f"Preço mínimo atual em loja portuguesa: {_fmt_eur(req.pt_store_min_price_eur)}."
        if req.pt_store_min_price_eur
        else "Sem referência de preço de loja física."
    )

    prompt = (
        "És um especialista em vendas rápidas no OLX.pt e Facebook Marketplace em Portugal.\n"
        "Escreve SEMPRE em Português de Portugal (PT-PT natural, NUNCA Português do Brasil).\n"
        f"Produto: {req.normalized_model} (Marca: {req.brand or 'N/D'})\n"
        f"Estado: {req.condition}\n"
        f"Preço de publicação sugerido (já inclui +10% de margem para negociação): {_fmt_eur(fallback.suggested_list_price)}\n"
        f"{store_context}\n"
        f"Entrega/Localização: {req.location}\n"
        f"Notas adicionais: {req.extra_notes or 'Nenhuma'}\n\n"
        "Regras:\n"
        "- olx_title: máximo 70 caracteres, incluir Marca + Modelo + Estado + 'Entrega em Mão / Envio 24h'.\n"
        "- olx_description: persuasiva, direta, transmite confiança, menciona MB WAY e CTT Expresso 24h, sem exageros.\n"
        "- marketplace_description: versão mais curta e direta para Facebook Marketplace.\n"
        'Devolve APENAS JSON válido com: {"olx_title": "...", "olx_description": "...", "marketplace_description": "..."}'
    )

    url = (
        f"https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    payload = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": 0.4,
            "responseMimeType": "application/json",
        },
    }

    try:
        async with httpx.AsyncClient(timeout=12.0) as client:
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
            title = str(parsed.get("olx_title", "")).strip()
            olx_desc = str(parsed.get("olx_description", "")).strip()
            mkt_desc = str(parsed.get("marketplace_description", "")).strip()
            if title and olx_desc and mkt_desc:
                return GenerateAdResponse(
                    olx_title=title[:70],
                    olx_description=olx_desc,
                    marketplace_description=mkt_desc,
                    suggested_list_price=fallback.suggested_list_price,
                    min_acceptable_price=fallback.min_acceptable_price,
                    generated_by=f"gemini:{settings.gemini_model}",
                )
    except Exception as exc:
        logger.debug("Fallback para template PT-PT (Gemini indisponível): %s", exc)

    return fallback
