# Backlog published on claims (uak plan)

Append-only; added to .uak/TASKS.md from main. Why: adding tasks never waits for a PR.
## PAY-020 · Pagar desde la web (iPhone y cualquier teléfono)

- **Type:** feature
- **Priority:** P2
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C4 · `docs/concepto-respaldo.md` §4.2
- **Depends on:** PAY-001
- **Uses contract:** PAY-002, PAY-008
- **Paths:** server/app/static/pagar/, server/tests/test_pagar_web.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `/static/pagar/` abre en Safari de iPhone y en Chrome de Android, sin instalar nada (se puede "Agregar a pantalla de inicio").
  - Botón grande **Pagar** → cámara del navegador (`getUserMedia` + lector de QR en JS) → `POST /api/pay/scan` con el `qrString`.
  - Pantalla "Esperando a <respaldo>…" con polling cada 2 s → "¡<Respaldo> ya pagó!" en grande (con voz si el navegador la permite). Vencido: "<Respaldo> no confirmó. ¿Lo intento otra vez?".
  - Si no hay cámara o se niega el permiso: opción de escribir el código corto de la caja.
  - Mismo estilo que `web/DESIGN.md`: contraste 7:1, botones grandes, español sin jerga. Sin funciones de AURA (no opera otras apps): es el núcleo "escanea y alguien de confianza paga".
- **Verify:** `cd server && python -m pytest -q tests/test_pagar_web.py`
- **Next step:** página estática con el lector de QR y un test que verifique que `/static/pagar/` se sirve y llama a `/api/pay/scan`.
