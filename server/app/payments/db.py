"""SQLite de negocios y cobros de caja (PAY-024). Ruta: `AURA_DB_PATH` (por defecto server/data/aura.db).

Se lee la variable en cada conexión: los tests usan una base temporal y "reiniciar la app" no pierde nada.
"""
import os
import sqlite3
import tempfile
from pathlib import Path

from app.config import SERVER_DIR

DEFAULT_PATH = SERVER_DIR / "data" / "aura.db"
SEED_NEGOCIOS = (("don-pepe", "Abarrotes Don Pepe", "5500000000", "demo-token-don-pepe"),)

_SCHEMA = """
CREATE TABLE IF NOT EXISTS negocios (
  id TEXT PRIMARY KEY, nombre TEXT NOT NULL, celular TEXT NOT NULL, clabe TEXT, token TEXT NOT NULL, creado TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS cobros (
  sale_id TEXT PRIMARY KEY, comercio TEXT NOT NULL, monto REAL NOT NULL, concepto TEXT NOT NULL, idc TEXT,
  qr_string TEXT, expira TEXT);
CREATE INDEX IF NOT EXISTS cobros_idc ON cobros(idc);
"""


def db_path() -> Path:
    env = os.environ.get("AURA_DB_PATH")
    if env:
        return Path(env)
    if os.environ.get("PYTEST_CURRENT_TEST"):  # PAY-034: los tests sin AURA_DB_PATH no ensucian server/data/
        return Path(tempfile.gettempdir()) / "aura-tests" / "aura.db"
    return DEFAULT_PATH


def connect() -> sqlite3.Connection:
    p = db_path()
    p.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(p, timeout=10)
    con.row_factory = sqlite3.Row
    con.executescript(_SCHEMA)
    con.executemany("INSERT OR IGNORE INTO negocios(id,nombre,celular,clabe,token,creado) VALUES (?,?,?,NULL,?,'seed')",
                    SEED_NEGOCIOS)
    con.commit()
    return con
