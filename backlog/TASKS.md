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

## PAY-021 · Conectar en AURA la voz de pagos (PAY-011), Cobrar (PAY-012), Vender (PAY-015), QR desconocido a respaldo (PAY-016) y tienda (PAY-014) (follow-up of PAY-010)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-010
- **Follow-up of:** PAY-010
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/, app/src/main/java/com/aura/mvp/payments/scan/, app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt, app/src/main/java/com/aura/mvp/presentation/MainActivity.kt, app/src/main/java/com/aura/mvp/engine/AuraContainer.kt, app/src/test/java/com/aura/mvp/payments/ui/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Conectar en AURA la voz de pagos (PAY-011), Cobrar (PAY-012), Vender (PAY-015), QR desconocido a respaldo (PAY-016) y tienda (PAY-014)
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.ui.*"`

## PAY-022 · Parser de voz de pagos: no robar comandos normales (respaldo de fotos, pagar la luz, cobro de la luz, vender en Facebook) (follow-up of PAY-011)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-011
- **Follow-up of:** PAY-011
- **Paths:** app/src/main/java/com/aura/mvp/engine/local/IntentPrompt.kt, app/src/main/java/com/aura/mvp/engine/local/GemmaIntentParser.kt, app/src/main/java/com/aura/mvp/payments/voice/, app/src/test/java/com/aura/mvp/payments/voice/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Parser de voz de pagos: no robar comandos normales (respaldo de fotos, pagar la luz, cobro de la luz, vender en Facebook)
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.voice.*"`

## PAY-023 · Decodificador QR con zxing-core (dependencia aprobada por el humano en chat) y conectar ScreenQrPayAgent en AURA (follow-up of PAY-014)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-014
- **Follow-up of:** PAY-014
- **Paths:** server/app/routers/tienda.py, server/app/static/tienda/, server/tests/test_tienda.py, app/src/main/java/com/aura/mvp/payments/agent/, app/src/test/java/com/aura/mvp/payments/agent/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Decodificador QR con zxing-core (dependencia aprobada por el humano en chat) y conectar ScreenQrPayAgent en AURA
- **Verify:** `cd server && python -m pytest -q tests/test_tienda.py`
