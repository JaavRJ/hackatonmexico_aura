"""Pago delegado (PAY-008): el usuario escanea el QR de un comercio y su respaldo paga con un push CoDi."""
import uuid
from datetime import datetime, timedelta, timezone
from threading import RLock
from typing import Optional

from app.payments import caja, circle, rules
from app.payments.reconcile import expirar_vencidos
from app.payments.state import get_store
from app.schemas.api import PagoEstadoResponse, ResultadoScan, ScanResponse
from app.schemas.models import EstadoCobro, EstadoPago, EstadoVinculo, Pago
from app.schemas.pey import MIN_EXPIRATION, PushCreateRequest, idc_from_qr_string

_lock = RLock()
_info: dict[str, dict] = {}  # pago_id -> {vinculo, respaldo, comercio, usuario}
_registrados: set[str] = set()  # pagos ya sumados al límite diario


def reset() -> None:
    with _lock:
        _info.clear(); _registrados.clear()


def _respaldo(usuario: str) -> Optional[dict]:
    return next((r for r in circle.listar(usuario) if r["estado"] == EstadoVinculo.VERIFICADO), None)


def _existente(sale_id: str) -> Optional[Pago]:
    store = get_store()
    with store.lock:
        return next((p for p in store.pagos.values()
                     if p.cobro == sale_id and p.id in _info and p.estado != EstadoPago.VENCIDO), None)


def scan(usuario: str, qr_string: str, con_permiso: bool = False) -> ScanResponse:
    """Lanza PeyError si pey rechaza el push."""
    idc = idc_from_qr_string(qr_string)
    cobro = caja.find_by_idc(idc) if idc else None
    if cobro is None:
        return ScanResponse(conocido=False, resultado=ResultadoScan.DESCONOCIDO)
    base = dict(conocido=True, monto=cobro.monto, comercio=cobro.comercio)
    with _lock:
        previo = _existente(cobro.sale_id)
        if previo is not None:  # reintento del mismo escaneo: no se cobra dos veces
            return ScanResponse(resultado=ResultadoScan.ENVIADO, pago_id=previo.id,
                                respaldo=_info[previo.id]["respaldo"], **base)
        est = caja.estado(cobro.sale_id)
        if est is None or est.estado != EstadoCobro.ABIERTO:
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, motivo="Este cobro ya no está disponible", **base)
        resp = _respaldo(usuario)
        if resp is None:
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, motivo="Sin respaldo verificado", **base)
        now = datetime.now(timezone.utc)
        pago = Pago(id=f"pg_{uuid.uuid4().hex[:12]}", quienPide=usuario, quienPaga=resp["celular"], cobro=cobro.sale_id,
                    monto=cobro.monto, concepto=f"{usuario} · {cobro.comercio}"[:40],
                    estado=EstadoPago.ENVIADO_AL_RESPALDO, creado=now, actualizado=now,
                    expira=now + timedelta(seconds=MIN_EXPIRATION))
        if not con_permiso:
            ev = rules.evaluate(pago, resp["vinculo_id"], cobro.comercio)
            if not ev.permitido:
                return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, respaldo=resp["nombre"],
                                    motivo=ev.motivo, **base)
        push = circle.get_pey().create_push(PushCreateRequest(
            amount=cobro.monto, phoneNumber=resp["celular"], concept=pago.concepto, expiration=MIN_EXPIRATION,
            metadata={"saleId": cobro.sale_id, "requester": usuario}))
        pago.codi_id, pago.transaction_id = push.codiId, push.transactionId
        get_store().add(pago)
        _info[pago.id] = {"vinculo": resp["vinculo_id"], "respaldo": resp["nombre"],
                          "comercio": cobro.comercio, "usuario": usuario}
        caja.marcar_delegada(cobro.sale_id, resp["nombre"], pago.id)
        return ScanResponse(resultado=ResultadoScan.ENVIADO, pago_id=pago.id, respaldo=resp["nombre"], **base)


def estado_pago(pago_id: str) -> Optional[PagoEstadoResponse]:
    store = get_store()
    expirar_vencidos(store)
    pago = store.get(pago_id)
    if pago is None:
        return None
    info = _info.get(pago_id)
    if info and pago.estado == EstadoPago.PAGADO:
        with _lock:
            if pago_id not in _registrados:
                _registrados.add(pago_id)
                rules.record_paid(info["vinculo"], pago, info["comercio"])
    return PagoEstadoResponse(pago_id=pago.id, estado=pago.estado, monto=pago.monto,
                              comercio=info["comercio"] if info else None, respaldo=info["respaldo"] if info else None,
                              transaction_id=pago.transaction_id, actualizado=pago.actualizado)
