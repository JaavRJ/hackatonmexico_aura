"""Caja del comercio (PAY-007): cobros con QR CoDi y su estado en vivo.

PAY-008 usa: `find_by_idc`, `get_cobro`, `marcar_delegada`, `estado`. El QR se registra también como un Pago
(`qr-<saleId>`, con `codi_id` = IDC) para que un pago directo del QR (webhook) lo marque PAGADO.
"""
import secrets
import uuid
from datetime import datetime, timedelta, timezone
from threading import RLock
from typing import Callable, Optional

from fastapi import HTTPException

from app.payments import db, negocios
from app.payments.state import get_store
from app.pey.base import PeyClient
from app.schemas.api import CajaCobroEstado
from app.schemas.models import Cobro, EstadoCobro, Pago
from app.schemas.models import EstadoPago as E
from app.schemas.pey import QrCreateRequest

__all__ = ["crear_cobro", "get_cobro", "find_by_idc", "marcar_delegada", "estado", "set_pey_factory", "reset"]

EXPIRATION = 360
_lock = RLock()
_cobros: dict[str, Cobro] = {}
_by_idc: dict[str, str] = {}
_delegadas: dict[str, tuple[str, str]] = {}  # sale_id -> (nombre del respaldo, pago_id)
_pey_cache: dict[str, PeyClient] = {}
_factory: Optional[Callable[[str], PeyClient]] = None


def set_pey_factory(factory: Optional[Callable[[str], PeyClient]]) -> None:
    """Pruebas/demo: `factory(comercio) -> PeyClient`. None restaura HttpPey (credencial del equipo)."""
    global _factory
    _factory = factory
    _pey_cache.clear()


def reset() -> None:
    with _lock:
        _cobros.clear(); _by_idc.clear(); _delegadas.clear()


def pey_for(comercio: str) -> PeyClient:
    if _factory:
        return _factory(comercio)
    if comercio not in _pey_cache:
        from app.pey.client import HttpPey
        _pey_cache[comercio] = HttpPey()  # demo: la credencial del equipo; una por comercio cuando haya registro
    return _pey_cache[comercio]


def _qr_pago_id(sale_id: str) -> str:
    return f"qr-{sale_id}"


def crear_cobro(comercio: str, monto: float, concepto: str = "", now: Optional[datetime] = None) -> Cobro:
    # Con un PeyClient inyectado (pruebas/demo) no se exige alta; en producción solo cobran negocios registrados
    # (don-pepe se siembra). Todos los QR salen sin bankAccountId: caen en la cuenta CoDi de la clave del equipo.
    if _factory is None and not negocios.existe(comercio):
        raise HTTPException(404, "comercio no registrado")
    now = now or datetime.now(timezone.utc)
    sale_id = uuid.uuid4().hex[:12]
    num_ref = str(secrets.randbelow(9_999_999) + 1)
    qr = pey_for(comercio).create_qr(QrCreateRequest(
        amount=monto, concept=concepto or None, expiration=EXPIRATION, numRef=num_ref,
        metadata={"saleId": sale_id},
    ))
    expira = now + timedelta(seconds=EXPIRATION)
    cobro = Cobro(saleId=sale_id, comercio=comercio, monto=monto, concepto=concepto, idc=qr.id,
                  qrString=qr.qrString, estado=EstadoCobro.ABIERTO, expira=expira)
    with _lock:
        _cobros[sale_id] = cobro
        _by_idc[qr.id] = sale_id
    _guardar(cobro)
    get_store().add(Pago(id=_qr_pago_id(sale_id), quienPide=comercio, quienPaga="", cobro=sale_id, monto=monto,
                         concepto=concepto, codiId=qr.id, creado=now, actualizado=now, expira=expira))
    return cobro


def _guardar(c: Cobro) -> None:
    con = db.connect()
    try:
        con.execute("INSERT OR REPLACE INTO cobros(sale_id,comercio,monto,concepto,idc,qr_string,expira) VALUES (?,?,?,?,?,?,?)",
                    (c.sale_id, c.comercio, c.monto, c.concepto, c.idc, c.qr_string, c.expira.isoformat() if c.expira else None))
        con.commit()
    finally:
        con.close()


def _cargar(where: str, arg: str) -> Optional[Cobro]:
    """Cobro guardado en disco (tras reiniciar la app). El estado se deriva de los Pagos con `estado()`."""
    con = db.connect()
    try:
        r = con.execute(f"SELECT * FROM cobros WHERE {where}=?", (arg,)).fetchone()
    finally:
        con.close()
    if r is None:
        return None
    cobro = Cobro(saleId=r["sale_id"], comercio=r["comercio"], monto=r["monto"], concepto=r["concepto"], idc=r["idc"],
                  qrString=r["qr_string"], estado=EstadoCobro.ABIERTO,
                  expira=datetime.fromisoformat(r["expira"]) if r["expira"] else None)
    with _lock:
        _cobros[cobro.sale_id] = cobro
        if cobro.idc:
            _by_idc[cobro.idc] = cobro.sale_id
    return cobro


def get_cobro(sale_id: str) -> Optional[Cobro]:
    return _cobros.get(sale_id) or _cargar("sale_id", sale_id)


def find_by_idc(idc: str) -> Optional[Cobro]:
    sale = _by_idc.get(idc)
    return _cobros.get(sale) if sale else _cargar("idc", idc)


def marcar_delegada(sale_id: str, respaldo_nombre: str, pago_id: str) -> bool:
    """Un pago delegado empezó para la venta: la caja oculta el QR. False si la venta no existe."""
    with _lock:
        if get_cobro(sale_id) is None:
            return False
        _delegadas[sale_id] = (respaldo_nombre, pago_id)
    return True


def estado(sale_id: str, now: Optional[datetime] = None) -> Optional[CajaCobroEstado]:
    """Deriva el estado de la venta desde los Pagos del almacén (fuente de verdad: webhooks)."""
    cobro = get_cobro(sale_id)
    if cobro is None:
        return None
    now = now or datetime.now(timezone.utc)
    store = get_store()
    with store.lock:
        qr_pago = store.get(_qr_pago_id(sale_id))
        deleg = _delegadas.get(sale_id)
        deleg_pago = store.get(deleg[1]) if deleg else None
        nombre = deleg[0] if deleg else None
        if deleg_pago is not None and deleg_pago.estado == E.PAGADO:
            est = EstadoCobro.PAGADO
        elif qr_pago is not None and qr_pago.estado == E.PAGADO:
            est, nombre = EstadoCobro.PAGADO, None
        elif any(p is not None and p.estado == E.POR_CONCILIAR for p in (qr_pago, deleg_pago)):
            est = EstadoCobro.POR_CONCILIAR
        elif deleg_pago is not None and deleg_pago.estado in (E.VENCIDO, E.RECHAZADO_POR_REGLA):
            est = EstadoCobro.VENCIDO  # el respaldo no pagó; con el QR oculto toca cobrar otra vez
        elif deleg:
            est = EstadoCobro.DELEGADO
        elif cobro.expira and now > cobro.expira:
            est = EstadoCobro.VENCIDO
        else:
            est = EstadoCobro.ABIERTO
    cobro.estado = est
    return CajaCobroEstado(saleId=sale_id, estado=est, monto=cobro.monto, respaldo=nombre)
