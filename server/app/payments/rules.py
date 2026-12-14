"""Reglas del respaldo (PAY-009). `evaluate` decide; el almacén en memoria guarda reglas y pagos hechos.

Contrato para PAY-008:
  evaluate(pago, vinculo, comercio=None, ahora=None) -> EvaluacionRegla(permitido, motivo)
  record_paid(vinculo, pago, ahora=None)  # llamar cuando el pago pasa a PAGADO (suma al límite diario)
"""
from datetime import datetime, time
from threading import RLock
from typing import Callable, Optional

from app.schemas import EvaluacionRegla, Pago, Regla

_lock = RLock()
_reglas: dict[str, Regla] = {}
_pagos: dict[str, list[dict]] = {}  # vinculo -> [{pagoId, monto, comercio, concepto, transactionId, cuando}]
_paneles: dict[str, dict[str, dict]] = {}  # token -> vinculo -> {nombre, estado}
_bloqueados: dict[str, list[str]] = {}  # vinculo -> negocios bloqueados por el tutor (PAY-028)
_puede_solo: dict[str, bool] = {}  # vinculo -> el respaldo permite que el usuario pague solo (PAY-037). Por defecto False.
# ¿está el negocio registrado en AURA? Permisivo por defecto; PAY-024 puede inyectar el registro real.
_registro: Callable[[str], bool] = lambda comercio: True


def reset() -> None:
    with _lock:
        _reglas.clear()
        _pagos.clear()
        _paneles.clear()
        _bloqueados.clear()
        _puede_solo.clear()
    set_registro_lookup(None)


def set_puede_pagar_solo(vinculo: str, valor: bool) -> None:
    """`puedePagarSolo` del tutor: si es False, el usuario con respaldo no puede pagar sin permiso (PAY-037)."""
    with _lock:
        _puede_solo[vinculo] = bool(valor)


def puede_pagar_solo(vinculo: str) -> bool:
    with _lock:
        return _puede_solo.get(vinculo, False)


def set_registro_lookup(fn: Optional[Callable[[str], bool]]) -> None:
    global _registro
    _registro = fn or (lambda comercio: True)


def _norm(c: str) -> str:
    return c.strip().casefold()


def set_bloqueados(vinculo: str, comercios: list[str]) -> list[str]:
    limpios: list[str] = []
    for c in comercios:
        if c.strip() and _norm(c) not in {_norm(x) for x in limpios}:
            limpios.append(c.strip())
    with _lock:
        _bloqueados[vinculo] = limpios
    return list(limpios)


def get_bloqueados(vinculo: str) -> list[str]:
    with _lock:
        return list(_bloqueados.get(vinculo, []))


def add_bloqueado(vinculo: str, comercio: str) -> list[str]:
    return set_bloqueados(vinculo, get_bloqueados(vinculo) + [comercio])


def remove_bloqueado(vinculo: str, comercio: str) -> list[str]:
    return set_bloqueados(vinculo, [c for c in get_bloqueados(vinculo) if _norm(c) != _norm(comercio)])


def set_regla(regla: Regla) -> Regla:
    with _lock:
        _reglas[regla.vinculo] = regla
    return regla


def get_regla(vinculo: str) -> Regla:
    with _lock:
        return _reglas.get(vinculo) or Regla(vinculo=vinculo)


def record_paid(vinculo: str, pago: Pago, comercio: Optional[str] = None, ahora: Optional[datetime] = None) -> None:
    with _lock:
        _pagos.setdefault(vinculo, []).append({
            "pagoId": pago.id, "monto": pago.monto, "comercio": comercio, "concepto": pago.concepto,
            "transactionId": pago.transaction_id, "cuando": (ahora or datetime.now()).isoformat(),
        })


def historial(vinculo: str) -> list[dict]:
    with _lock:
        return list(_pagos.get(vinculo, []))


def gastado_hoy(vinculo: str, ahora: datetime) -> float:
    with _lock:
        return round(sum(p["monto"] for p in _pagos.get(vinculo, [])
                         if datetime.fromisoformat(p["cuando"]).date() == ahora.date()), 2)


def link_panel(token: str, vinculo: str, nombre: str, estado: str = "VERIFICADO") -> None:
    """Asocia un token del panel a un respaldo (lo llama el flujo del círculo)."""
    with _lock:
        _paneles.setdefault(token, {})[vinculo] = {"nombre": nombre, "estado": estado}


def panel_vinculos(token: str) -> dict[str, dict]:
    with _lock:
        return dict(_paneles.get(token, {}))


def _en_horario(ini: Optional[time], fin: Optional[time], t: time) -> bool:
    if ini is None or fin is None:
        return True
    if ini <= fin:
        return ini <= t <= fin
    return t >= ini or t <= fin  # cruza medianoche


def check(regla: Regla, monto: float, comercio: Optional[str], ahora: datetime, gastado: float,
          bloqueados: Optional[list[str]] = None) -> EvaluacionRegla:
    if comercio and bloqueados and _norm(comercio) in {_norm(b) for b in bloqueados}:
        return EvaluacionRegla(permitido=False, motivo="Negocio bloqueado por el tutor")
    if comercio and not _registro(comercio):
        return EvaluacionRegla(permitido=False, motivo="Negocio no registrado en AURA")
    if regla.maximo_por_pago is not None and monto > regla.maximo_por_pago:
        return EvaluacionRegla(permitido=False, motivo=f"Pasa del máximo por pago (${regla.maximo_por_pago:.2f})")
    if regla.limite_diario is not None and round(gastado + monto, 2) > regla.limite_diario:
        return EvaluacionRegla(permitido=False, motivo=f"Pasa del límite diario (${regla.limite_diario:.2f}; ya van ${gastado:.2f})")
    if regla.comercios_permitidos and comercio not in regla.comercios_permitidos:
        return EvaluacionRegla(permitido=False, motivo="Comercio fuera de los permitidos")
    if not _en_horario(regla.hora_inicio, regla.hora_fin, ahora.time()):
        return EvaluacionRegla(permitido=False, motivo="Fuera del horario permitido")
    return EvaluacionRegla(permitido=True)


def evaluate(pago: Pago, vinculo: str, comercio: Optional[str] = None, ahora: Optional[datetime] = None) -> EvaluacionRegla:
    """permitido=False significa `necesita_permiso`; `motivo` explica cuál regla se rompe."""
    ahora = ahora or datetime.now()
    return check(get_regla(vinculo), pago.monto, comercio, ahora, gastado_hoy(vinculo, ahora), get_bloqueados(vinculo))
