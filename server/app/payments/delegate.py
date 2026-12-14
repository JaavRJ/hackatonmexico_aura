"""Pago delegado (PAY-008): el usuario escanea el QR de un comercio y su respaldo paga con un push CoDi."""
import hmac
import secrets
import uuid
import os
from datetime import datetime, timedelta, timezone
from threading import RLock
from typing import Optional

from app.payments import caja, circle, rules
from app.payments.reconcile import MARGEN_SEGUNDOS, expirar_vencidos
from app.payments.state import get_store, mark_vencido
from app.pey.base import PeyError
from app.pey.fake import FakePey
from app.schemas.api import PagoEstadoResponse, ResultadoScan, ScanResponse
from app.schemas.models import EstadoCobro, EstadoPago, EstadoVinculo, Pago
from app.schemas.pey import MIN_EXPIRATION, PushCreateRequest, idc_from_qr_string

_lock = RLock()
_info: dict[str, dict] = {}  # pago_id -> {vinculo, respaldo, comercio, usuario}
_registrados: set[str] = set()  # pagos ya sumados al límite diario
_cadenas: dict[str, dict] = {}  # sale_id -> {usuario, con_permiso, pagos[], vinculos[]}: cascada de respaldos
_timeout_demo: Optional[int] = None
_ABIERTOS = (EstadoPago.SOLICITADO, EstadoPago.ENVIADO_AL_RESPALDO)


def reset() -> None:
    global _timeout_demo
    with _lock:
        _info.clear(); _registrados.clear(); _cadenas.clear()
        _timeout_demo = None


def set_cascada_timeout(segundos: Optional[int]) -> None:
    """Segundos que espera cada respaldo antes de pasar al siguiente. Solo con FakePey (demo/pruebas)."""
    global _timeout_demo
    _timeout_demo = segundos


def _timeout() -> tuple[int, int]:
    """(segundos de espera por respaldo, margen). Con pey real: MIN_EXPIRATION (≥ 360 s) y margen de reconcile."""
    t = _timeout_demo
    if t is None and os.environ.get("AURA_CASCADA_TIMEOUT_S"):
        t = int(os.environ["AURA_CASCADA_TIMEOUT_S"])
    if t is not None and t > 0 and isinstance(circle.get_pey(), FakePey):
        return t, 0
    return MIN_EXPIRATION, MARGEN_SEGUNDOS


def _respaldo(usuario: str) -> Optional[dict]:
    return next(iter(_respaldos(usuario)), None)


def _respaldos(usuario: str) -> list[dict]:
    """Respaldos verificados, en orden de prioridad."""
    return [r for r in circle.listar(usuario) if r["estado"] == EstadoVinculo.VERIFICADO]


def _existente(sale_id: str) -> Optional[Pago]:
    store = get_store()
    with store.lock:
        return next((p for p in store.pagos.values()
                     if p.cobro == sale_id and p.id in _info and p.estado != EstadoPago.VENCIDO), None)


def _nuevo_pago(usuario: str, resp: dict, cobro) -> Pago:
    now = datetime.now(timezone.utc)
    return Pago(id=f"pg_{uuid.uuid4().hex[:12]}", quienPide=usuario, quienPaga=resp["celular"], cobro=cobro.sale_id,
                monto=cobro.monto, concepto=f"{usuario} · {cobro.comercio}"[:40],
                estado=EstadoPago.ENVIADO_AL_RESPALDO, creado=now, actualizado=now,
                expira=now + timedelta(seconds=_timeout()[0]))


def _lanzar(pago: Pago, resp: dict, cobro, usuario: str) -> None:
    """Manda el push al respaldo y registra el pago como el cobro vigente de la venta."""
    token = secrets.token_urlsafe(24)  # secreto del respaldo para rechazar este push; jamás sale por GET
    push = circle.get_pey().create_push(PushCreateRequest(
        amount=cobro.monto, phoneNumber=resp["celular"], concept=pago.concepto, expiration=MIN_EXPIRATION,
        metadata={"saleId": cobro.sale_id, "requester": usuario}))
    pago.codi_id, pago.transaction_id = push.codiId, push.transactionId
    get_store().add(pago)
    _info[pago.id] = {"vinculo": resp["vinculo_id"], "respaldo": resp["nombre"],
                      "comercio": cobro.comercio, "usuario": usuario, "token": token}
    caja.marcar_delegada(cobro.sale_id, resp["nombre"], pago.id)


def _avanzar(sale_id: str) -> Optional[Pago]:
    """Cascada: pasa al siguiente respaldo SOLO si el push vigente ya venció o fue rechazado (estado VENCIDO).
    Nunca hay dos push vivos de la misma venta. Devuelve el pago vigente (o None si la venta no tiene cascada)."""
    with _lock:
        ch = _cadenas.get(sale_id)
        if ch is None:
            return None
        store = get_store()
        vigente = store.get(ch["pagos"][-1])
        _, margen = _timeout()
        now = datetime.now(timezone.utc)
        with store.lock:
            if vigente.estado in _ABIERTOS and vigente.expira and now > vigente.expira + timedelta(seconds=margen):
                mark_vencido(vigente)
        if vigente.estado != EstadoPago.VENCIDO:
            return vigente  # abierto, pagado o por conciliar: no hay segundo push
        est = caja.estado(sale_id)
        cobro = caja.get_cobro(sale_id)
        if cobro is None or est is None or est.estado in (EstadoCobro.PAGADO, EstadoCobro.POR_CONCILIAR):
            return vigente
        for resp in _respaldos(ch["usuario"]):
            if resp["vinculo_id"] in ch["vinculos"]:
                continue
            ch["vinculos"].append(resp["vinculo_id"])
            nuevo = _nuevo_pago(ch["usuario"], resp, cobro)
            if not ch["con_permiso"] and not rules.evaluate(nuevo, resp["vinculo_id"], cobro.comercio).permitido:
                continue
            try:
                _lanzar(nuevo, resp, cobro, ch["usuario"])
            except PeyError:
                continue
            ch["pagos"].append(nuevo.id)
            return nuevo
        return vigente


class RechazoNoAutorizado(Exception):
    """El token no es el del respaldo que recibió el push."""


class RechazoPendiente(Exception):
    """pey no confirmó que el push vigente esté terminado: no se avanza (se espera su vencimiento natural)."""


_VIVOS = {None, "", "PENDING", "PAID", "PROCESSING", "CREATED"}  # estados de pey en que el push sigue vivo o cobrado


def token_rechazo(pago_id: str) -> Optional[str]:
    """Secreto de rechazo del push, para la capa que notifica al respaldo (no viaja a pey: test_delegate fija la metadata). No es público."""
    with _lock:
        return _info.get(pago_id, {}).get("token")


def _push_terminado(pago: Pago) -> bool:
    """Con pey real: True solo si pey confirma que el push NO sigue vivo ni cobrado. Cualquier duda = False.
    Con FakePey (simulación) no hay push real que duplicar."""
    pey = circle.get_pey()
    if isinstance(pey, FakePey):
        return True
    if not pago.transaction_id:
        return False
    try:
        st = pey.get_transaction(pago.transaction_id).status
    except Exception:
        return False
    return str(st or "").upper() not in _VIVOS


def rechazar(pago_id: str, token: Optional[str] = None) -> Optional[dict]:
    """El respaldo rechazó el push: se cierra (VENCIDO, motivo "rechazado") y se pasa al siguiente.
    Exige el token del respaldo (secreto por push) y que pey confirme el push terminado antes de avanzar."""
    store = get_store()
    pago = store.get(pago_id)

    def vigente() -> bool:
        ch = _cadenas.get(pago.cobro) if pago else None
        return (pago is not None and pago.id in _info and pago.estado in _ABIERTOS
                and ch is not None and ch["pagos"][-1] == pago.id)

    with _lock:
        if not vigente():
            return None
        esperado = _info[pago.id]["token"]
    if token is None:
        ok = isinstance(circle.get_pey(), FakePey)  # demo con FakePey: sin token; con pey real es obligatorio
    else:
        ok = hmac.compare_digest(token.encode(), esperado.encode())
    if not ok:
        raise RechazoNoAutorizado()
    terminado = _push_terminado(pago)  # llamada a pey fuera del lock
    with _lock:
        if not vigente():  # cambió mientras se consultaba a pey
            return None
        if not terminado:
            raise RechazoPendiente()  # el push puede seguir vivo en pey: nunca dos vivos
        with store.lock:
            mark_vencido(pago, "rechazado")
        nuevo = _avanzar(pago.cobro)
        return {"pagoId": nuevo.id, "estado": nuevo.estado.value, "respaldo": _info[nuevo.id]["respaldo"]}


def _pagar_yo(usuario: str, celular: str, resp: Optional[dict], cobro, base: dict) -> ScanResponse:
    """pagador=yo: el push CoDi va al celular del propio usuario. Sin cascada de respaldos: solo hay un cobro.
    Si tiene respaldo y su `puedePagarSolo` es False, necesita permiso; si es True, pasan los límites del respaldo.
    `conPermiso` no aplica aquí: el respaldo no ve este push, así que no puede haberlo autorizado."""
    if resp is not None:
        if not rules.puede_pagar_solo(resp["vinculo_id"]):
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, respaldo=resp["nombre"],
                                motivo="Tu respaldo tiene que darte permiso para pagar solo", **base)
    quien = {"celular": celular, "vinculo_id": resp["vinculo_id"] if resp else None, "nombre": usuario}
    pago = _nuevo_pago(usuario, quien, cobro)
    if resp is not None:
        ev = rules.evaluate(pago, resp["vinculo_id"], cobro.comercio)
        if not ev.permitido:
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, respaldo=resp["nombre"],
                                motivo=ev.motivo, **base)
    _lanzar(pago, quien, cobro, usuario)
    return ScanResponse(resultado=ResultadoScan.ENVIADO, pago_id=pago.id, respaldo=usuario, **base)


def scan(usuario: str, qr_string: str, con_permiso: bool = False, pagador: str = "respaldo",
         celular: Optional[str] = None) -> ScanResponse:
    """Lanza PeyError si pey rechaza el push."""
    idc = idc_from_qr_string(qr_string)
    cobro = caja.find_by_idc(idc) if idc else None
    if cobro is None:
        return ScanResponse(conocido=False, resultado=ResultadoScan.DESCONOCIDO)
    base = dict(conocido=True, monto=cobro.monto, comercio=cobro.comercio)
    with _lock:
        _avanzar(cobro.sale_id)
        previo = _existente(cobro.sale_id)
        if previo is not None:  # reintento del mismo escaneo: no se cobra dos veces
            return ScanResponse(resultado=ResultadoScan.ENVIADO, pago_id=previo.id,
                                respaldo=_info[previo.id]["respaldo"], **base)
        est = caja.estado(cobro.sale_id)
        if est is None or est.estado != EstadoCobro.ABIERTO:
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, motivo="Este cobro ya no está disponible", **base)
        resp = _respaldo(usuario)
        if pagador == "yo" and celular:
            return _pagar_yo(usuario, celular, resp, cobro, base)
        if resp is None:
            return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, motivo="Sin respaldo verificado", **base)
        pago = _nuevo_pago(usuario, resp, cobro)
        if not con_permiso:
            ev = rules.evaluate(pago, resp["vinculo_id"], cobro.comercio)
            if not ev.permitido:
                return ScanResponse(resultado=ResultadoScan.NECESITA_PERMISO, respaldo=resp["nombre"],
                                    motivo=ev.motivo, **base)
        _lanzar(pago, resp, cobro, usuario)
        _cadenas[cobro.sale_id] = {"usuario": usuario, "con_permiso": con_permiso,
                                   "pagos": [pago.id], "vinculos": [resp["vinculo_id"]]}
        return ScanResponse(resultado=ResultadoScan.ENVIADO, pago_id=pago.id, respaldo=resp["nombre"], **base)


def estado_pago(pago_id: str) -> Optional[PagoEstadoResponse]:
    store = get_store()
    expirar_vencidos(store)
    pedido = store.get(pago_id)
    if pedido is None:
        return None
    pago = (_avanzar(pedido.cobro) if pedido.id in _info and pedido.cobro else None) or pedido
    info = _info.get(pago.id)
    if info and info["vinculo"] and pago.estado == EstadoPago.PAGADO:  # pago propio sin respaldo: no suma a ningún límite
        with _lock:
            if pago.id not in _registrados:
                _registrados.add(pago.id)
                rules.record_paid(info["vinculo"], pago, info["comercio"])
    return PagoEstadoResponse(pago_id=pago_id, estado=pago.estado, monto=pago.monto,
                              comercio=info["comercio"] if info else None, respaldo=info["respaldo"] if info else None,
                              transaction_id=pago.transaction_id, actualizado=pago.actualizado)
