from fastapi import APIRouter, HTTPException

from app.payments import circle
from app.pey.base import PeyError
from app.schemas import CircleInviteRequest, CircleInviteResponse, CircleListResponse, RespaldoItem

router = APIRouter(tags=["circle"])


@router.post("/api/circle/invite", response_model=CircleInviteResponse, response_model_by_alias=True)
def invite(body: CircleInviteRequest) -> CircleInviteResponse:
    try:
        v, pago = circle.invitar(body.usuario, body.respaldo.nombre, body.respaldo.celular)
    except PeyError:
        raise HTTPException(502, "pey no pudo enviar el cobro de alta")
    return CircleInviteResponse(vinculo_id=v.id, estado=v.estado, pago_id=pago.id, expira=pago.expira)


@router.get("/api/circle/{usuario}", response_model=CircleListResponse, response_model_by_alias=True)
def listar(usuario: str) -> CircleListResponse:
    return CircleListResponse(usuario=usuario, respaldos=[RespaldoItem(**r) for r in circle.listar(usuario)])
