#!/usr/bin/env bash
# Smoke del producto: prepara server/.venv si falta y corre todas las pruebas del backend.
set -euo pipefail
cd "$(dirname "$0")/../server"
if [ -x .venv/Scripts/python.exe ]; then py=.venv/Scripts/python.exe
elif [ -x .venv/bin/python ]; then py=.venv/bin/python
else
  base=$(command -v python3 || command -v python)
  "$base" -m venv .venv
  if [ -x .venv/Scripts/python.exe ]; then py=.venv/Scripts/python.exe; else py=.venv/bin/python; fi
fi
"$py" -m pytest --version >/dev/null 2>&1 || "$py" -m pip install -q -r requirements.txt
"$py" -m pytest -q --tb=short -x
