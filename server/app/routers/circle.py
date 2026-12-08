from typing import Optional

from fastapi import APIRouter, Header, HTTPException

from app.payments import circle, delegate
from app.pey.base import PeyError
from app.schemas.api import ApiModel
from app.schemas import CircleInviteRequest, CircleInviteResponse, CircleListResponse, RespaldoItem

router = APIRouter(tags=["circle"])


class OrdenRequest(ApiModel):
    vinculo_ids: list[str]


@router.post("/api/circle/invite", response_model=CircleInviteResponse, response_model_by_alias=True)
def invite(body: CircleInviteRequest) -> CircleInviteResponse:
    try:
        v, pago = circle.invitar(body.usuario, body.respaldo.nombre, body.respaldo.celular)
    except PeyError:
        raise HTTPException(502, "pey no pudo enviar el cobro de alta")
    return CircleInviteResponse(vinculo_id=v.id, estado=v.estado, pago_id=pago.id, expira=pago.expira)


@router.put("/api/circle/{usuario}/orden", response_model=CircleListResponse, response_model_by_alias=True)
def ordenar(usuario: str, body: OrdenRequest) -> CircleListResponse:
    if not circle.ordenar(usuario, body.vinculo_ids):
        raise HTTPException(422, "los vinculoIds deben ser respaldos de este usuario, sin repetir")
    return listar(usuario)


@router.post("/api/circle/pago/{pago_id}/rechazo")
def rechazo(pago_id: str, x_respaldo_token: Optional[str] = Header(None)) -> dict:
    """El respaldo rechazó el push: se pasa al siguiente respaldo en orden (si hay).
    Header X-Respaldo-Token = secreto del push entregado solo al respaldo."""
    try:
        r = delegate.rechazar(pago_id, x_respaldo_token)
    except delegate.RechazoNoAutorizado:
        raise HTTPException(403, "token de respaldo inválido")
    except delegate.RechazoPendiente:
        raise HTTPException(409, "pey no confirmó que el push haya terminado; se espera su vencimiento")
    if r is None:
        raise HTTPException(404, "pago delegado no encontrado o ya no está abierto")
    return r


@router.get("/api/circle/{usuario}", response_model=CircleListResponse, response_model_by_alias=True)
def listar(usuario: str) -> CircleListResponse:
    return CircleListResponse(usuario=usuario, respaldos=[RespaldoItem(**r) for r in circle.listar(usuario)])
