from datetime import datetime, time
from typing import Optional

from fastapi import APIRouter, Query
from pydantic import BaseModel, Field

from app.payments import rules
from app.schemas import Regla, ReglaRequest, ReglaResponse

router = APIRouter(tags=["rules"])


def _t(v):
    return time.fromisoformat(v) if v else None


@router.put("/api/rules/{vinculo}", response_model=ReglaResponse, response_model_by_alias=True)
def put_rules(vinculo: str, body: ReglaRequest) -> Regla:
    return rules.set_regla(Regla(
        vinculo=vinculo, limite_diario=body.limite_diario, maximo_por_pago=body.maximo_por_pago,
        comercios_permitidos=body.comercios_permitidos, hora_inicio=_t(body.hora_inicio), hora_fin=_t(body.hora_fin),
    ))


class BloqueadosBody(BaseModel):
    comercios: list[str] = Field(default_factory=list)


class BloqueoBody(BaseModel):
    comercio: str = Field(min_length=1)


@router.get("/api/rules/{vinculo}")
def get_rules(vinculo: str, limite: int = Query(10, ge=1, le=100), ahora: Optional[datetime] = None) -> dict:
    """Vista del Tutor: límites, negocios bloqueados, gastado hoy y últimos pagos (más recientes primero)."""
    ahora = ahora or datetime.now()
    return {
        "regla": rules.get_regla(vinculo).model_dump(by_alias=True, mode="json"),
        "bloqueados": rules.get_bloqueados(vinculo),
        "gastadoHoy": rules.gastado_hoy(vinculo, ahora),
        "pagosRecientes": list(reversed(rules.historial(vinculo)))[:limite],
    }


@router.put("/api/rules/{vinculo}/bloqueados")
def put_bloqueados(vinculo: str, body: BloqueadosBody) -> dict:
    return {"bloqueados": rules.set_bloqueados(vinculo, body.comercios)}


@router.post("/api/rules/{vinculo}/bloqueados")
def post_bloqueado(vinculo: str, body: BloqueoBody) -> dict:
    return {"bloqueados": rules.add_bloqueado(vinculo, body.comercio)}


@router.delete("/api/rules/{vinculo}/bloqueados/{comercio}")
def delete_bloqueado(vinculo: str, comercio: str) -> dict:
    return {"bloqueados": rules.remove_bloqueado(vinculo, comercio)}


@router.get("/api/panel")
def panel(t: str = Query(min_length=1)) -> dict:
    """Datos del panel del respaldo: sus vínculos, reglas e historial."""
    return {"respaldos": [
        {"vinculoId": v, **info, "regla": rules.get_regla(v).model_dump(by_alias=True, mode="json"),
         "historial": rules.historial(v)}
        for v, info in rules.panel_vinculos(t).items()
    ]}
