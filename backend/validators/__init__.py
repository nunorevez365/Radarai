# /backend/validators/__init__.py
from validators.kuantokusta import KuantoKustaResult, KuantoKustaValidator
from validators.olx import OlxResult, OlxValidator

__all__ = [
    "KuantoKustaResult",
    "KuantoKustaValidator",
    "OlxResult",
    "OlxValidator",
]
