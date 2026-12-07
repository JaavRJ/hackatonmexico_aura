from fastapi import APIRouter, HTTPException

from app.payments import caja
from app.pey.base import PeyError
from app.schemas import CajaCobroEstado, CajaCobroRequest, CajaCobroResponse

router = APIRouter(tags=["caja"])


@router.post("/api/caja/{comercio}/cobros", response_model=CajaCobroResponse, response_model_by_alias=True)
def crear_cobro(comercio: str, body: CajaCobroRequest) -> CajaCobroResponse:
    try:
        c = caja.crear_cobro(comercio, body.monto, body.concepto)
    except PeyError as e:
        raise HTTPException(502, f"pey: {e.type}")
    return CajaCobroResponse(saleId=c.sale_id, idc=c.idc, qrString=c.qr_string, expira=c.expira)


@router.get("/api/caja/{comercio}/cobros/{sale_id}", response_model=CajaCobroEstado, response_model_by_alias=True)
def estado_cobro(comercio: str, sale_id: str) -> CajaCobroEstado:
    cobro = caja.get_cobro(sale_id)
    if cobro is None or cobro.comercio != comercio:
        raise HTTPException(404, "venta no encontrada")
    return caja.estado(sale_id)
