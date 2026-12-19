# /backend/connectors/__init__.py
from connectors.aliexpress import AliExpressConnector
from connectors.chollometro import ChollometroConnector, RawDealCandidate

__all__ = [
    "AliExpressConnector",
    "ChollometroConnector",
    "RawDealCandidate",
]
