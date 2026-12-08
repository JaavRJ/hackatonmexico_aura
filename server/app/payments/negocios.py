"""Negocios dados de alta (PAY-024). Todos cobran a la cuenta CoDi de la clave del equipo: la CLABE solo se guarda."""
import re
import secrets
import unicodedata
from typing import Optional

from app.payments import db

__all__ = ["alta", "get", "existe"]


def _slug(nombre: str) -> str:
    s = unicodedata.normalize("NFKD", nombre).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", "-", s).strip("-")[:40] or "negocio"


def alta(nombre: str, celular: str, clabe: Optional[str] = None) -> dict:
    base = _slug(nombre)
    token = secrets.token_urlsafe(24)
    con = db.connect()
    try:
        id_, n = base, 1
        while con.execute("SELECT 1 FROM negocios WHERE id=?", (id_,)).fetchone():
            n += 1
            id_ = f"{base}-{n}"
        con.execute("INSERT INTO negocios(id,nombre,celular,clabe,token,creado) VALUES (?,?,?,?,?,datetime('now'))",
                    (id_, nombre, celular, clabe, token))
        con.commit()
    finally:
        con.close()
    return {"id": id_, "nombre": nombre, "celular": celular, "clabe": clabe, "token": token}


def get(id_: str) -> Optional[dict]:
    """El negocio sin su token."""
    con = db.connect()
    try:
        r = con.execute("SELECT id,nombre,celular,clabe FROM negocios WHERE id=?", (id_,)).fetchone()
    finally:
        con.close()
    return dict(r) if r else None


def existe(id_: str) -> bool:
    return get(id_) is not None
