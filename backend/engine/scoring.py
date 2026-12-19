# /backend/engine/scoring.py
from dataclasses import dataclass
from typing import Optional

from schemas import OriginEnum, SaturationEnum, SignalEnum


@dataclass(frozen=True)
class ScoringOutput:
    total_cost_eur: float
    quick_sale_price_eur: float
    negotiation_buffer_eur: float
    net_profit_eur: float
    roi_percent: float
    pt_price_ratio: Optional[float]
    saturation_level: SaturationEnum
    score: int
    signal: SignalEnum
    decision_reason: str


def classify_saturation(olx_competitors_count: int) -> SaturationEnum:
    if olx_competitors_count < 10:
        return SaturationEnum.LOW
    if olx_competitors_count <= 25:
        return SaturationEnum.MEDIUM
    return SaturationEnum.HIGH


def _fmt_eur(value: float) -> str:
    return f"{value:.2f}".replace(".", ",") + "€"


def evaluate_deal(
    buy_price_eur: float,
    shipping_cost_eur: float,
    origin: OriginEnum,
    pt_store_min_price_eur: Optional[float],
    olx_median_price_eur: Optional[float],
    olx_competitors_count: int,
) -> ScoringOutput:
    """
    Motor de decisão 'Semáforo de Compra' calibrado para o mercado português.
    Elimina falsos negócios quando lojas PT (Worten, PCDiga, Norauto, Radio Popular,
    KuantoKusta) ou o OLX já praticam preços próximos do custo total.
    """
    total_cost = round(max(0.0, buy_price_eur) + max(0.0, shipping_cost_eur), 2)
    saturation = classify_saturation(max(0, olx_competitors_count))

    valid_pt = pt_store_min_price_eur if (pt_store_min_price_eur is not None and pt_store_min_price_eur > 0) else None
    valid_olx = olx_median_price_eur if (olx_median_price_eur is not None and olx_median_price_eur > 0) else None

    pt_price_ratio: Optional[float] = None
    if valid_pt is not None and total_cost > 0:
        pt_price_ratio = round(valid_pt / total_cost, 2)

    if total_cost <= 0:
        return ScoringOutput(
            total_cost_eur=0.0,
            quick_sale_price_eur=0.0,
            negotiation_buffer_eur=0.0,
            net_profit_eur=0.0,
            roi_percent=0.0,
            pt_price_ratio=None,
            saturation_level=saturation,
            score=0,
            signal=SignalEnum.RED,
            decision_reason="Custo total inválido (<= 0€). Negócio descartado automaticamente.",
        )

    # Sem referência de mercado em Portugal -> descartar para evitar compras às cegas
    if valid_pt is None and valid_olx is None:
        return ScoringOutput(
            total_cost_eur=total_cost,
            quick_sale_price_eur=0.0,
            negotiation_buffer_eur=0.0,
            net_profit_eur=round(-total_cost, 2),
            roi_percent=-100.0,
            pt_price_ratio=None,
            saturation_level=saturation,
            score=0,
            signal=SignalEnum.RED,
            decision_reason=(
                "Sem referência de preço confirmada no KuantoKusta.pt nem no OLX.pt. "
                "Descartado pela regra anti-falsos negócios."
            ),
        )

    # Preço Venda Rápida PT:
    # - Ambas as fontes: min(85% do menor preço Loja PT, mediana OLX)
    # - Apenas uma fonte: aplica margem de segurança adicional de 10%
    if valid_pt is not None and valid_olx is not None:
        pt_cap = valid_pt * 0.85
        quick_sale = min(pt_cap, valid_olx)
        single_source_warning = False
    elif valid_pt is not None:
        quick_sale = (valid_pt * 0.85) * 0.90
        single_source_warning = True
    else:
        quick_sale = valid_olx * 0.90  # type: ignore[operator]
        single_source_warning = True

    quick_sale = round(quick_sale, 2)
    negotiation_buffer = round(quick_sale * 0.10, 2)
    net_profit = round((quick_sale - negotiation_buffer) - total_cost, 2)
    roi_percent = round((net_profit / total_cost) * 100.0, 2)

    # Cálculo de Score (0 a 100)
    profit_pts = min(35.0, max(0.0, (net_profit / 60.0) * 35.0))
    roi_pts = min(30.0, max(0.0, (roi_percent / 80.0) * 30.0))

    if saturation == SaturationEnum.LOW:
        saturation_pts = 20.0
    elif saturation == SaturationEnum.MEDIUM:
        saturation_pts = 12.0
    else:
        saturation_pts = 3.0

    if origin in (OriginEnum.UE, OriginEnum.PT_LOCAL):
        origin_pts = 10.0
    else:
        origin_pts = 2.0 if total_cost < 150.0 else 0.0

    ratio_pts = 0.0
    if pt_price_ratio is not None:
        ratio_pts = min(5.0, max(0.0, ((pt_price_ratio - 1.20) / 0.80) * 5.0))
    elif not single_source_warning:
        ratio_pts = 2.5

    raw_score = int(round(profit_pts + roi_pts + saturation_pts + origin_pts + ratio_pts))
    score = max(0, min(100, raw_score))

    # Regras de Semáforo (Anti-Falsos Negócios Portugal)
    # 1. Rejeição imediata por risco alfandegário fora da regra IOSS (<150€)
    if origin == OriginEnum.CHINA_IOSS and total_cost >= 150.0:
        return ScoringOutput(
            total_cost_eur=total_cost,
            quick_sale_price_eur=quick_sale,
            negotiation_buffer_eur=negotiation_buffer,
            net_profit_eur=net_profit,
            roi_percent=roi_percent,
            pt_price_ratio=pt_price_ratio,
            saturation_level=saturation,
            score=min(score, 20),
            signal=SignalEnum.RED,
            decision_reason=(
                f"Envio da China com custo total de {_fmt_eur(total_cost)} (>= 150€): "
                "fora da isenção IOSS e sujeito a desalfandegamento/IVA/taxas em Portugal."
            ),
        )

    # 2. Rejeição imediata por lucro insuficiente ou preço em loja PT demasiado próximo
    if net_profit < 15.0:
        return ScoringOutput(
            total_cost_eur=total_cost,
            quick_sale_price_eur=quick_sale,
            negotiation_buffer_eur=negotiation_buffer,
            net_profit_eur=net_profit,
            roi_percent=roi_percent,
            pt_price_ratio=pt_price_ratio,
            saturation_level=saturation,
            score=min(score, 35),
            signal=SignalEnum.RED,
            decision_reason=(
                f"Falso negócio descartado: lucro líquido estimado de {_fmt_eur(net_profit)} "
                f"(abaixo do mínimo de 15,00€ após folga negocial de 10% no OLX)."
            ),
        )

    if pt_price_ratio is not None and pt_price_ratio < 1.35:
        return ScoringOutput(
            total_cost_eur=total_cost,
            quick_sale_price_eur=quick_sale,
            negotiation_buffer_eur=negotiation_buffer,
            net_profit_eur=net_profit,
            roi_percent=roi_percent,
            pt_price_ratio=pt_price_ratio,
            saturation_level=saturation,
            score=min(score, 35),
            signal=SignalEnum.RED,
            decision_reason=(
                f"Falso negócio descartado: lojas portuguesas já vendem a {_fmt_eur(valid_pt or 0.0)} "
                f"({pt_price_ratio:.2f}x do custo total {_fmt_eur(total_cost)}), margem insuficiente."
            ),
        )

    # 3. Classificação GREEN (COMPRAR JÁ)
    pt_ratio_ok_for_green = (pt_price_ratio is not None and pt_price_ratio >= 1.65) or (
        pt_price_ratio is None and net_profit >= 30.0 and roi_percent >= 50.0
    )

    if (
        net_profit >= 25.0
        and roi_percent >= 40.0
        and saturation in (SaturationEnum.LOW, SaturationEnum.MEDIUM)
        and pt_ratio_ok_for_green
    ):
        sat_label = "baixa" if saturation == SaturationEnum.LOW else "média"
        ratio_text = (
            f" e loja PT a {pt_price_ratio:.2f}x do custo"
            if pt_price_ratio is not None
            else " (validado com margem extra de segurança no OLX)"
        )
        return ScoringOutput(
            total_cost_eur=total_cost,
            quick_sale_price_eur=quick_sale,
            negotiation_buffer_eur=negotiation_buffer,
            net_profit_eur=net_profit,
            roi_percent=roi_percent,
            pt_price_ratio=pt_price_ratio,
            saturation_level=saturation,
            score=score,
            signal=SignalEnum.GREEN,
            decision_reason=(
                f"Oportunidade forte: lucro líquido estimado de {_fmt_eur(net_profit)} "
                f"(ROI {roi_percent:.1f}%), saturação {sat_label} no OLX "
                f"({olx_competitors_count} anúncios){ratio_text}."
            ),
        )

    # 4. Classificação YELLOW (ANALISAR)
    reasons = [
        f"lucro líquido estimado de {_fmt_eur(net_profit)} (ROI {roi_percent:.1f}%)",
    ]
    if saturation == SaturationEnum.HIGH:
        reasons.append(f"saturação alta no OLX ({olx_competitors_count} anúncios)")
    elif pt_price_ratio is not None and pt_price_ratio < 1.65:
        reasons.append(f"preço em loja PT apenas {pt_price_ratio:.2f}x acima do custo")
    elif roi_percent < 40.0:
        reasons.append("ROI abaixo do alvo ideal de 40%")
    if single_source_warning:
        reasons.append("apenas uma fonte PT disponível (aplicada margem extra de 10%)")

    return ScoringOutput(
        total_cost_eur=total_cost,
        quick_sale_price_eur=quick_sale,
        negotiation_buffer_eur=negotiation_buffer,
        net_profit_eur=net_profit,
        roi_percent=roi_percent,
        pt_price_ratio=pt_price_ratio,
        saturation_level=saturation,
        score=min(score, 79),
        signal=SignalEnum.YELLOW,
        decision_reason="Analisar antes de comprar: " + "; ".join(reasons) + ".",
    )
