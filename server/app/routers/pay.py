from fastapi import APIRouter, HTTPException

from app.payments import delegate
from app.pey.base import PeyError
from app.schemas import PagoEstadoResponse, ScanRequest, ScanResponse

router = APIRouter(tags=["pay"])


@router.post("/api/pay/scan", response_model=ScanResponse, response_model_by_alias=True)
def scan(body: ScanRequest) -> ScanResponse:
    try:
        return delegate.scan(body.usuario, body.qr_string, body.con_permiso, body.pagador, body.celular)
    except PeyError:
        raise HTTPException(502, "pey no pudo enviar el cobro al respaldo")


@router.get("/api/pay/{pago_id}", response_model=PagoEstadoResponse, response_model_by_alias=True)
def estado(pago_id: str) -> PagoEstadoResponse:
    r = delegate.estado_pago(pago_id)
    if r is None:
        raise HTTPException(404, "pago no encontrado")
    return r
