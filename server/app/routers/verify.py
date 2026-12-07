from fastapi import APIRouter, HTTPException

from app.payments import verify
from app.pey.base import PeyError

router = APIRouter(tags=["verify"])


@router.post("/api/verify", response_model=verify.VerifyResponse, response_model_by_alias=True)
def crear(body: verify.VerifyRequest) -> verify.VerifyResponse:
    try:
        return verify.verificar(body)
    except verify.NoVerificado as e:
        raise HTTPException(403, str(e))
    except PeyError:
        raise HTTPException(502, "pey no pudo enviar la verificación")


@router.get("/api/verify/{verificacion_id}", response_model=verify.VerifyResponse, response_model_by_alias=True)
def estado(verificacion_id: str) -> verify.VerifyResponse:
    r = verify.estado(verificacion_id)
    if r is None:
        raise HTTPException(404, "verificación no encontrada")
    return r
