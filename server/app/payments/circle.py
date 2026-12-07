"""Círculo de confianza: alta de un respaldo con un push de $0.01 ("Alta AURA <usuario>").

El estado del Vínculo se deriva del Pago del push en el PagoStore: PAGADO → VERIFICADO,
VENCIDO → VENCIDO, el resto PENDIENTE. Reintentar un VENCIDO crea otro push sobre el mismo Vínculo.
"""
import uuid
from datetime import datetime, timedelta, timezone
from threading import RLock
from typing import Optional

from app.payments import rules
from app.payments.reconcile import expirar_vencidos
from app.payments.state import get_store
from app.pey.base import PeyClient
from app.schemas.models import EstadoPago as P
from app.schemas.models import EstadoVinculo as V
from app.schemas.models import Pago, Vinculo
from app.schemas.pey import MIN_EXPIRATION, PushCreateRequest

MONTO_ALTA = 0.01
_lock = RLock()
_vinculos: dict[str, Vinculo] = {}
_info: dict[str, dict] = {}  # vinculo.id -> {nombre, celular, pago}
_pey: Optional[PeyClient] = None


def set_pey(client: Optional[PeyClient]) -> None:
    """Inyecta el cliente de pey (FakePey en pruebas). None vuelve al HttpPey real."""
    global _pey
    _pey = client


def get_pey() -> PeyClient:
    global _pey
    if _pey is None:
        from app.pey.client import HttpPey
        _pey = HttpPey()
    return _pey


def reset() -> None:
    with _lock:
        _vinculos.clear()
        _info.clear()


def _sync(v: Vinculo) -> Vinculo:
    """Alinea el estado del Vínculo con el de su Pago del push."""
    pago = get_store().get(_info[v.id]["pago"])
    if pago is None or v.estado == V.VERIFICADO:
        return v
    if pago.estado == P.PAGADO:
        v.estado, v.verificado_con = V.VERIFICADO, pago.transaction_id
        # el id del vínculo hace de token del panel del respaldo
        rules.link_panel(v.id, v.id, _info[v.id]["nombre"])
    elif pago.estado == P.VENCIDO:
        v.estado = V.VENCIDO
    return v


def refrescar() -> None:
    expirar_vencidos(get_store())
    with _lock:
        for v in _vinculos.values():
            _sync(v)


def _push(usuario: str, celular: str, expiration: int) -> Pago:
    resp = get_pey().create_push(PushCreateRequest(
        amount=MONTO_ALTA, phoneNumber=celular, concept=f"Alta AURA {usuario}"[:40],
        expiration=expiration, metadata={"tipo": "alta", "usuario": usuario},
    ))
    now = datetime.now(timezone.utc)
    return get_store().add(Pago(
        id=f"pg_{uuid.uuid4().hex[:12]}", quienPide=usuario, quienPaga=celular, monto=MONTO_ALTA,
        concepto=f"Alta AURA {usuario}", codiId=resp.codiId, transactionId=resp.transactionId,
        estado=P.ENVIADO_AL_RESPALDO, creado=now, actualizado=now, expira=now + timedelta(seconds=expiration),
    ))


def invitar(usuario: str, nombre: str, celular: str, expiration: int = MIN_EXPIRATION) -> tuple[Vinculo, Pago]:
    refrescar()
    with _lock:
        existente = next((v for v in _vinculos.values()
                          if v.usuario == usuario and _info[v.id]["celular"] == celular), None)
        if existente and existente.estado != V.VENCIDO:  # PENDIENTE o VERIFICADO: no se duplica
            return existente, get_store().get(_info[existente.id]["pago"])
        pago = _push(usuario, celular, expiration)
        if existente:  # reintento
            existente.estado = V.PENDIENTE
            _info[existente.id].update(pago=pago.id, nombre=nombre)
            return existente, pago
        v = Vinculo(id=f"vn_{uuid.uuid4().hex[:12]}", usuario=usuario, respaldo=celular)
        _vinculos[v.id] = v
        _info[v.id] = {"nombre": nombre, "celular": celular, "pago": pago.id}
        return v, pago


def listar(usuario: str) -> list[dict]:
    refrescar()
    with _lock:
        return [{"vinculo_id": v.id, "nombre": _info[v.id]["nombre"],
                 "celular": _info[v.id]["celular"], "estado": v.estado}
                for v in _vinculos.values() if v.usuario == usuario]
