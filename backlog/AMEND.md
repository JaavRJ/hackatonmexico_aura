# Amended tasks (uak plan --amend)

Append-only; the last section of an ID replaces its section in the backlog. Why: Paths can grow before review.

## PAY-024 · Negocios: alta multi-negocio guardada en disco, cobros a la CLABE del equipo

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C2 · plan acordado 2026-12-08 (cada negocio se da de alta; demo: todo cobra a la cuenta CoDi de la clave del equipo)
- **Depends on:** None
- **Uses contract:** PAY-002
- **Paths:** server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/tests/test_negocios.py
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
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/RoleScreen.kt, app/src/main/java/com/aura/mvp/payments/ui/RolePrefs.kt, app/src/test/java/com/aura/mvp/payments/ui/RolePrefsTest.kt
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
- **Depends on:** None
- **Uses contract:** PAY-005, PAY-003
- **Paths:** scripts/webhook_e2e.py, server/tests/test_webhook_e2e.py, docs/webhook-e2e.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - `scripts/webhook_e2e.py --base URL` despierta el deploy (`/health`), comprueba que el webhook tiene secreto (POST sin firma → 401) y reporta cada paso en una línea.
  - `--celular N --live` crea un push real de $0.01 con `POST /api/charge` y consulta `GET /api/charge/{id}` hasta `PAGADO` (solo lo marca el webhook firmado) o `VENCIDO`; imprime los segundos.
  - Sin `--live` no crea cobros; nunca imprime claves ni el celular completo.
  - `docs/webhook-e2e.md`: los 3 pasos manuales que solo el humano puede hacer (clave y secreto en Render, URL del webhook en el portal de pey, deploy) y cómo correr el script.
- **Verify:** `cd server && python -m pytest -q tests/test_webhook_e2e.py`
- **Next step:** test con httpx MockTransport para health, 401 y la espera de PAGADO.
## PAY-030 · Entrega v2: video, textos y declaración con el flujo nuevo

- **Type:** docs
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** reglas 10.1 (video ≤ 3 min con cobro CoDi real, demo pública, ≤ 500 y ≤ 1000 palabras, componentes previos)
- **Depends on:** PAY-003
- **Uses contract:** PAY-024, PAY-025
- **Paths:** docs/entrega/, docs/demo/, IDEA.md
- **Freeze-Allowed:** yes
- **Acceptance:**
  - El guion y el video muestran: negocio crea cobro → usuario escanea → respaldo recibe CoDi real → webhook → "Pagado".
  - Descripción e instrucciones actualizadas a multi-negocio, Modo Tutor y web iPhone; componentes previos declarados.
  - Video grabado antes del 14 de diciembre (entran nuevas reglas de CoDi).
  - El guion y el video muestran el caso 1 (escaneo en caja → el respaldo paga → "Pagado") y el caso 2 (pedido por voz con el MCP → "sí" → pagado). Si PAY-043 no está en verde el 12 dic a las 14:00, el caso 2 va con MCP Inspector y capturas.
  - Se quitan de `IDEA.md` §4 (paso 3), `docs/entrega/descripcion.md` y el guion las promesas de "QR de cualquier comercio" y "tomar el QR de la pantalla" (caso 3 descartado el 2026-12-09).
  - Frase del pitch: "Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco."
- **Verify:** `test -s docs/entrega/descripcion.md && test -s docs/demo/guion.md`
- **Next step:** actualizar el guion después de que PAY-003 pase.
## PAY-037 · Contrato: quién paga (`pagador: yo | respaldo`)

- **Type:** contract
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C4 · casos 1 y 2
- **Depends on:** None
- **Uses contract:** PAY-002, PAY-008, PAY-028
- **Paths:** server/app/schemas/api.py, server/app/payments/delegate.py, server/app/payments/rules.py, server/tests/test_pagador.py, app/src/main/java/com/aura/mvp/payments/api/PaymentsDtos.kt, server/app/routers/pay.py, server/tests/fixtures/api/scan_request.json, docs/contract/api.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - `ScanRequest` acepta `pagador: "yo" | "respaldo"` (por defecto `respaldo`, así los clientes actuales no cambian).
  - Con `yo`, el push CoDi va al celular del propio usuario. No necesita respaldo, pero sigue el mismo cobro, sin doble cobro y con el webhook.
  - Regla del tutor `puedePagarSolo` (por defecto **false** si el usuario tiene respaldo): si es false, `yo` responde `NECESITA_PERMISO`. Así Sofi no se salta los límites de Laura.
  - El DTO de Android tiene el campo nuevo. Se avisa con `uak msg impact:PAY-037 --kind contract` antes del push.
- **Verify:** `cd server && python -m pytest -q tests/test_pagador.py tests/test_delegate.py tests/test_rules.py`
- **Next step:** test: `yo` sin respaldo → push al propio celular; `yo` con `puedePagarSolo=false` → `NECESITA_PERMISO`.

## PAY-041 · MCP de AURA Negocios: buscar y pedir, sin pagar

- **Type:** feature
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C3, C5 · caso 2
- **Depends on:** PAY-039, PAY-040
- **Uses contract:** PAY-040
- **Paths:** server/app/mcp/negocios.py, server/tests/test_mcp_negocios.py, docs/mcp.md, server/app/mcp/__init__.py
- **Freeze-Allowed:** no
- **Acceptance:** Herramientas: `listar_negocios`, `buscar_productos(texto, negocio?)`, `crear_pedido(negocio, items[{id, cantidad}])` y `estado_pedido(saleId)`. Cada una tiene una descripción en español y un esquema estricto., **No hay herramienta para pagar.** `crear_pedido` no acepta precios ni montos, y su respuesta trae el `qrString` para que la app lo pague después del "sí"., Un test con el cliente MCP en memoria recorre buscar → crear → estado (`ABIERTO`).
- **Verify:** `cd server && python -m pytest -q tests/test_mcp_negocios.py`
- **Next step:** registrar las 4 herramientas sobre `pedidos.py`.

## PAY-043 · AURA Pay: "pide mis tortillas" → confirmar → pagar

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C4, C5 · caso 2
- **Depends on:** PAY-037, PAY-042
- **Uses contract:** PAY-037, PAY-042
- **Paths:** app/src/main/java/com/aura/mvp/payments/order/, app/src/test/java/com/aura/mvp/payments/order/, app/src/main/java/com/aura/mvp/payments/voice/PaymentsVoice.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsVoiceHandler.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentFlow.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsRequestHost.kt
- **Freeze-Allowed:** no
- **Acceptance:** Por voz, "pide mis tortillas a Don Pepe" llama a `/api/asistente/pedido` y muestra una tarjeta: productos, total y quién paga ("Lo paga Laura" o "Lo pagas tú")., "Sí" llama a `POST /api/pay/scan` con el `qrString` y el `pagador`, y reusa las pantallas de espera y pagado de `PaymentFlow`. "No" cancela sin cobrar., Los tests con `FakePaymentsApi` cubren el sí, el no y el `NECESITA_PERMISO`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.order.*" --tests "com.aura.mvp.payments.voice.*"`
- **Next step:** caso de uso `OrderFlow` con fakes y su test.

