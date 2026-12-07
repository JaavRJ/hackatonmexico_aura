import io

import qrcode
from fastapi import APIRouter, HTTPException, Response

from app.payments import charge
from app.pey.base import PeyError
from app.schemas import ChargeRequest, ChargeResponse

router = APIRouter(tags=["charge"])


@router.post("/api/charge", response_model=ChargeResponse, response_model_by_alias=True)
def crear(body: ChargeRequest) -> ChargeResponse:
    try:
        return charge.cobrar(body)
    except charge.ChargeError as e:
        raise HTTPException(422, str(e))
    except PeyError:
        raise HTTPException(502, "pey no pudo crear el cobro")


@router.get("/api/charge/{cobro_id}", response_model=ChargeResponse, response_model_by_alias=True)
def estado(cobro_id: str) -> ChargeResponse:
    r = charge.estado(cobro_id)
    if r is None:
        raise HTTPException(404, "cobro no encontrado")
    return r


@router.get("/api/charge/{cobro_id}/qr.png")
def qr_png(cobro_id: str) -> Response:
    """PNG del qrString del cobro, para pintarlo a pantalla completa en el teléfono."""
    r = charge.estado(cobro_id)
    if r is None or not r.qr_string:
        raise HTTPException(404, "cobro sin QR")
    buf = io.BytesIO()
    qrcode.make(r.qr_string, box_size=12, border=2).save(buf, format="PNG")
    return Response(buf.getvalue(), media_type="image/png")
