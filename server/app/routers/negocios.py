from typing import Optional

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

from app.payments import negocios, rules

router = APIRouter(tags=["negocios"])

# PAY-034: las reglas rechazan comercios que no estan dados de alta en AURA.
rules.set_registro_lookup(negocios.existe)


class NegocioAlta(BaseModel):
    nombre: str = Field(min_length=1, max_length=80)
    celular: str = Field(pattern=r"^\d{10}$")
    clabe: Optional[str] = Field(None, pattern=r"^\d{18}$")


class NegocioPublicoOut(BaseModel):
    """Lo que ve cualquiera: sin celular ni CLABE (PAY-054)."""

    id: str
    nombre: str


class NegocioOut(NegocioPublicoOut):
    celular: str
    clabe: Optional[str] = None


class NegocioAltaOut(NegocioOut):
    token: str


@router.post("/negocios", response_model=NegocioAltaOut)
def alta(body: NegocioAlta) -> dict:
    return negocios.alta(body.nombre.strip(), body.celular, body.clabe)


@router.get("/negocios/{negocio_id}", response_model=NegocioPublicoOut)
def get_negocio(negocio_id: str) -> dict:
    n = negocios.get(negocio_id)
    if n is None:
        raise HTTPException(404, "negocio no encontrado")
    return n
