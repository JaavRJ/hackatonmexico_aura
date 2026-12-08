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
## PAY-024 · Negocios: alta multi-negocio guardada en disco, cobros a la CLABE del equipo

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C2 · plan acordado 2026-12-08 (cada negocio se da de alta; demo: todo cobra a la cuenta CoDi de la clave del equipo)
- **Depends on:** None
- **Uses contract:** PAY-002
- **Paths:** server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/app/schemas/negocios.py, server/tests/test_negocios.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /negocios` da de alta un negocio (nombre, celular de 10 dígitos, CLABE opcional solo guardada) y devuelve `id` (slug) y `token` de caja; `GET /negocios/{id}` lo devuelve sin el token.
  - Negocios y cobros de caja se guardan en SQLite (`AURA_DB_PATH`, por defecto `server/data/aura.db`) y sobreviven a reiniciar la app; los tests usan una base temporal.
  - `caja.crear_cobro(comercio, …)` rechaza comercios no registrados (404) salvo `don-pepe`, que se siembra al arrancar.
  - Todos los QR y push salen sin `bankAccountId`: el dinero cae en la cuenta CoDi de la clave del equipo (sin cuentas concentradoras de terceros).
- **Verify:** `cd server && python -m pytest -q tests/test_negocios.py tests/test_caja.py`
- **Next step:** escribir `test_negocios.py` (alta, persistencia al recrear la app, comercio desconocido → 404).

## PAY-025 · AURA Negocio: web instalable (PWA) para cualquier negocio

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C4 · plan acordado 2026-12-08 (Android y iPhone vía "Agregar a inicio")
- **Depends on:** None
- **Uses contract:** PAY-024
- **Paths:** server/app/static/negocio/, server/tests/test_negocio_web.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `/static/negocio/` tiene manifest, service worker e íconos; Chrome Android y Safari iOS la pueden instalar.
  - Pantalla de alta (nombre, celular) que llama `POST /negocios` y guarda el token en el dispositivo.
  - Caja: el tendero escribe el monto, sale el QR CoDi grande y el estado pasa a "Pagado" en vivo cuando llega el webhook.
  - Probada en un navegador real (Playwright) con movimiento reducido, en viewport móvil.
- **Verify:** `cd server && python -m pytest -q tests/test_negocio_web.py`
- **Next step:** copiar la lógica de `static/caja/` y parametrizarla por negocio.

## PAY-026 · Respaldos en orden: si el primero no paga, se cobra al siguiente

- **Type:** feature
- **Priority:** P1
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C3 · plan acordado 2026-12-08
- **Depends on:** None
- **Uses contract:** PAY-002
- **Paths:** server/app/payments/circle.py, server/app/payments/delegate.py, server/app/routers/circle.py, server/tests/test_cascada.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - Un usuario puede tener varios respaldos verificados con orden (`prioridad`).
  - El escaneo cobra al primero; se pasa al siguiente SOLO cuando el push anterior vence o es rechazado (nunca dos push vivos del mismo cobro), así no pagan dos.
  - Con el pey simulado, la cascada se puede acelerar por configuración para la demo; con pey real usa `expiration` ≥ 360 s.
- **Verify:** `cd server && python -m pytest -q tests/test_cascada.py tests/test_delegate.py tests/test_circle.py`
- **Next step:** test con dos respaldos: el primero vence → push al segundo; el primero paga → no hay segundo push.

## PAY-027 · AURA Pay: elegir rol al abrir (Voy a pagar / Soy tutor) sin usuario fijo

- **Type:** feature
- **Priority:** P1
- **Estimate:** 45 min
- **Rubric / Spec:** C4 · plan acordado 2026-12-08 (sin login; se quita el usuario fijo `laura`)
- **Depends on:** None
- **Uses contract:** PAY-002
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/RoleScreen.kt, app/src/main/java/com/aura/mvp/payments/ui/RolePrefs.kt, app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt, app/src/test/java/com/aura/mvp/payments/ui/RolePrefsTest.kt
- **Freeze-Allowed:** no
- **Acceptance:**
  - Primera vez: elegir "Voy a pagar" o "Soy tutor" y escribir el celular; se guarda y se puede cambiar en ajustes.
  - El usuario de los pagos sale de ese celular, no de la constante `laura`.
- **Verify:** `./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.ui.RolePrefsTest"`
- **Next step:** `RolePrefs` con DataStore y su test.

## PAY-028 · Modo Tutor: límites y bloqueo de negocios desde AURA Pay

- **Type:** feature
- **Priority:** P1
- **Estimate:** 60 min
- **Rubric / Spec:** C2, C4 · plan acordado 2026-12-08 (cualquier negocio de AURA, con límites y bloqueos)
- **Depends on:** None
- **Uses contract:** PAY-027
- **Paths:** server/app/payments/rules.py, server/app/routers/rules.py, server/tests/test_rules_bloqueo.py, app/src/main/java/com/aura/mvp/payments/ui/TutorScreen.kt
- **Freeze-Allowed:** no
- **Acceptance:**
  - Regla por defecto: se permite cualquier negocio registrado en AURA, con máximo por pago y por día.
  - El tutor puede bloquear negocios concretos; un negocio bloqueado → `NECESITA_PERMISO`.
  - En modo Tutor, AURA Pay muestra los últimos pagos y permite editar límites y bloqueos.
- **Verify:** `cd server && python -m pytest -q tests/test_rules_bloqueo.py tests/test_rules.py`
- **Next step:** test de bloqueo en `rules.evaluate`.

## PAY-029 · Pagar desde iPhone: lector QR en la web de pagar

- **Type:** feature
- **Priority:** P1
- **Estimate:** 30 min
- **Rubric / Spec:** C4 · plan acordado 2026-12-08 (el jurado puede no tener Android)
- **Depends on:** None
- **Uses contract:** None
- **Paths:** server/app/static/pagar/, server/tests/test_pagar_web.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - Si el navegador no tiene `BarcodeDetector` (Safari iOS), escanea con jsQR copiado en `static/pagar/vendor/` (dependencia nueva: requiere OK del humano antes de agregarla).
  - La página es instalable (manifest) y funciona por HTTPS en el deploy.
- **Verify:** `cd server && python -m pytest -q tests/test_pagar_web.py`
- **Next step:** pedir al humano el OK de jsQR (licencia Apache-2.0).

## PAY-030 · Entrega v2: video, textos y declaración con el flujo nuevo

- **Type:** docs
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** reglas 10.1 (video ≤ 3 min con cobro CoDi real, demo pública, ≤ 500 y ≤ 1000 palabras, componentes previos)
- **Depends on:** PAY-003
- **Uses contract:** PAY-024, PAY-025
- **Paths:** docs/entrega/, docs/demo/
- **Freeze-Allowed:** yes
- **Acceptance:**
  - El guion y el video muestran: negocio crea cobro → usuario escanea → respaldo recibe CoDi real → webhook → "Pagado".
  - Descripción e instrucciones actualizadas a multi-negocio, Modo Tutor y web iPhone; componentes previos declarados.
  - Video grabado antes del 14 de diciembre (entran nuevas reglas de CoDi).
- **Verify:** `test -s docs/entrega/descripcion.md && test -s docs/demo/guion.md`
- **Next step:** actualizar el guion después de que PAY-003 pase.
## PAY-031 · Webhook real en el deploy: prueba de punta a punta automatizada

- **Type:** feature
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C1 · reglas 6.2 (generar cobro CoDi y reaccionar a su resultado) y 10.1.3 (video del flujo completo)
- **Depends on:** PAY-003
- **Uses contract:** PAY-005
- **Paths:** scripts/webhook_e2e.py, server/tests/test_webhook_e2e.py, docs/webhook-e2e.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - `scripts/webhook_e2e.py --base URL` despierta el deploy (`/health`), comprueba que el webhook tiene secreto (POST sin firma → 401) y reporta cada paso en una línea.
  - `--celular N --live` crea un push real de $0.01 con `POST /api/charge` y consulta `GET /api/charge/{id}` hasta `PAGADO` (solo lo marca el webhook firmado) o `VENCIDO`; imprime los segundos.
  - Sin `--live` no crea cobros; nunca imprime claves ni el celular completo.
  - `docs/webhook-e2e.md`: los 3 pasos manuales que solo el humano puede hacer (clave y secreto en Render, URL del webhook en el portal de pey, deploy) y cómo correr el script.
- **Verify:** `cd server && python -m pytest -q tests/test_webhook_e2e.py`
- **Next step:** test con httpx MockTransport para health, 401 y la espera de PAGADO.

## PAY-032 · Rechazo seguro: POST /api/circle/pago/{id}/rechazo con auth y confirmado/cancelado en pey antes de avanzar al siguiente respaldo (nunca dos push vivos) (follow-up of PAY-026)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-026
- **Follow-up of:** PAY-026
- **Paths:** server/app/payments/circle.py, server/app/payments/delegate.py, server/app/routers/circle.py, server/tests/test_cascada.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - Rechazo seguro: POST /api/circle/pago/{id}/rechazo con auth y confirmado/cancelado en pey antes de avanzar al siguiente respaldo (nunca dos push vivos)
- **Verify:** `cd server && python -m pytest -q tests/test_cascada.py tests/test_delegate.py tests/test_circle.py`

## PAY-033 · Cablear AURA Pay: usuario de pagos desde RolePrefs.celular (adiós laura), RoleScreen al primer uso y desde ajustes, TutorScreen en la navegación del rol tutor (follow-up of PAY-021)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-021
- **Follow-up of:** PAY-021
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/, app/src/main/java/com/aura/mvp/payments/scan/, app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt, app/src/main/java/com/aura/mvp/presentation/MainActivity.kt, app/src/main/java/com/aura/mvp/engine/AuraContainer.kt, app/src/test/java/com/aura/mvp/payments/ui/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Cablear AURA Pay: usuario de pagos desde RolePrefs.celular (adiós laura), RoleScreen al primer uso y desde ajustes, TutorScreen en la navegación del rol tutor
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.ui.*"`

## PAY-034 · Conectar rules.set_registro_lookup al registro de negocios y que la base por defecto no ensucie server/data en tests (follow-up of PAY-024)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-024
- **Follow-up of:** PAY-024
- **Paths:** server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/tests/test_negocios.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - Conectar rules.set_registro_lookup al registro de negocios y que la base por defecto no ensucie server/data en tests
- **Verify:** `cd server && python -m pytest -q tests/test_negocios.py tests/test_caja.py`

## PAY-035 · Íconos PNG (180/192/512) para iOS en la web de pagar (follow-up of PAY-029)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-029
- **Follow-up of:** PAY-029
- **Paths:** server/app/static/pagar/, server/tests/test_pagar_web.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - Íconos PNG (180/192/512) para iOS en la web de pagar
- **Verify:** `cd server && python -m pytest -q tests/test_pagar_web.py`

## PAY-036 · Webhook real de pey: metadata trae números y objetos (422 evento desconocido) (follow-up of PAY-002)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-002
- **Follow-up of:** PAY-002
- **Paths:** server/app/schemas/, server/app/pey/__init__.py, server/app/pey/fake.py, server/app/pey/base.py, server/tests/fixtures/, server/tests/test_schemas.py, docs/contract/api.md, app/src/main/java/com/aura/mvp/payments/api/, app/src/test/java/com/aura/mvp/payments/api/, web/DESIGN.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - Webhook real de pey: metadata trae números y objetos (422 evento desconocido)
- **Verify:** `cd server && python -m pytest -q tests/test_schemas.py`
