"""Protección (PAY-013): comprobar que quien pide dinero por chat es quien dice ser.

Push de $0.01 SOLO a un respaldo ya VERIFICADO del círculo del usuario (PAY-006); cualquier otro contacto se
rechaza sin enviar nada. El push es un Pago del PagoStore (webhook por transaction_id → PAGADO).
PAGADO → "Sí era <nombre>"; VENCIDO → "No deposites nada" y aviso a los demás respaldos verificados.
"""
import unicodedata
import uuid
from datetime import datetime, timedelta, timezone
from threading import RLock
from typing import Optional

from pydantic import BaseModel, ConfigDict, Field

from app.payments import circle
from app.payments.reconcile import expirar_vencidos
from app.payments.state import get_store
from app.schemas.models import EstadoPago as P
from app.schemas.models import EstadoVinculo as V
from app.schemas.models import Pago
from app.schemas.pey import MIN_EXPIRATION, PushCreateRequest

MONTO_VERIFICACION = 0.01
_lock = RLock()
_ver: dict[str, dict] = {}   # verificacionId (= pagoId) -> {usuario, nombre, avisados}
_alertas: list[dict] = []    # avisos a respaldos por verificación vencida


class NoVerificado(ValueError):
    """El contacto no es un respaldo verificado del círculo: no se envía ningún push."""


class VerifyRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True)
    usuario: str = Field(min_length=1)
    contacto: str = Field(min_length=1)  # nombre o celular guardado


class VerifyResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True)
    verificacion_id: str = Field(alias="verificacionId")
    contacto: str
    estado: str  # PENDIENTE | CONFIRMADO | VENCIDO
    mensaje: Optional[str] = None
    expira: Optional[datetime] = None
    avisados: list[str] = []


def reset() -> None:
    with _lock:
        _ver.clear()
        _alertas.clear()


def alertas() -> list[dict]:
    return list(_alertas)


def _norm(s: str) -> str:
    s = unicodedata.normalize("NFD", s.strip().lower())
    return "".join(c for c in s if unicodedata.category(c) != "Mn")


def _buscar(usuario: str, contacto: str) -> dict:
    for r in circle.listar(usuario):
        if r["estado"] == V.VERIFICADO and (r["celular"] == contacto.strip() or _norm(r["nombre"]) == _norm(contacto)):
            return r
    raise NoVerificado("el contacto no es un respaldo verificado de tu círculo")


def verificar(req: VerifyRequest, expiration: int = MIN_EXPIRATION) -> VerifyResponse:
    r = _buscar(req.usuario, req.contacto)
    resp = circle.get_pey().create_push(PushCreateRequest(
        amount=MONTO_VERIFICACION, phoneNumber=r["celular"], concept=f"Verificar AURA {req.usuario}"[:40],
        expiration=expiration, metadata={"tipo": "verificacion", "usuario": req.usuario},
    ))
    now = datetime.now(timezone.utc)
    pago = get_store().add(Pago(
        id=f"vf_{uuid.uuid4().hex[:12]}", quienPide=req.usuario, quienPaga=r["celular"], monto=MONTO_VERIFICACION,
        concepto=f"Verificar AURA {req.usuario}"[:40], codiId=resp.codiId, transactionId=resp.transactionId,
        estado=P.ENVIADO_AL_RESPALDO, creado=now, actualizado=now, expira=now + timedelta(seconds=expiration),
    ))
    with _lock:
        _ver[pago.id] = {"usuario": req.usuario, "nombre": r["nombre"], "celular": r["celular"], "alertado": False}
    return _respuesta(pago.id)


def _respuesta(vid: str) -> VerifyResponse:
    info, pago = _ver[vid], get_store().get(vid)
    nombre = info["nombre"]
    if pago.estado == P.PAGADO:
        return VerifyResponse(verificacionId=vid, contacto=nombre, estado="CONFIRMADO",
                              mensaje=f"Sí era {nombre}", expira=pago.expira)
    if pago.estado == P.VENCIDO:
        with _lock:
            if not info["alertado"]:
                info["alertado"] = True
                info["avisados"] = [x["nombre"] for x in circle.listar(info["usuario"])
                                    if x["estado"] == V.VERIFICADO and x["celular"] != info["celular"]]
                _alertas.append({"verificacionId": vid, "usuario": info["usuario"], "contacto": nombre,
                                 "avisados": info["avisados"], "mensaje": f"{nombre} no confirmó una petición de dinero"})
        return VerifyResponse(verificacionId=vid, contacto=nombre, estado="VENCIDO", mensaje="No deposites nada",
                              expira=pago.expira, avisados=info["avisados"])
    return VerifyResponse(verificacionId=vid, contacto=nombre, estado="PENDIENTE", expira=pago.expira)


def estado(vid: str) -> Optional[VerifyResponse]:
    if vid not in _ver:
        return None
    expirar_vencidos(get_store())
    return _respuesta(vid)
