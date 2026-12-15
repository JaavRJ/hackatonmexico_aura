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
## PAY-037 · Contrato: quién paga (`pagador: yo | respaldo`)

- **Type:** contract
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C4 · casos 1 y 2
- **Depends on:** None
- **Uses contract:** PAY-002, PAY-008, PAY-028
- **Paths:** server/app/schemas/api.py, server/app/payments/delegate.py, server/app/payments/rules.py, server/tests/test_pagador.py, app/src/main/java/com/aura/mvp/payments/api/PaymentsDtos.kt
- **Freeze-Allowed:** no
- **Acceptance:**
  - `ScanRequest` acepta `pagador: "yo" | "respaldo"` (por defecto `respaldo`, así los clientes actuales no cambian).
  - Con `yo`, el push CoDi va al celular del propio usuario. No necesita respaldo, pero sigue el mismo cobro, sin doble cobro y con el webhook.
  - Regla del tutor `puedePagarSolo` (por defecto **false** si el usuario tiene respaldo): si es false, `yo` responde `NECESITA_PERMISO`. Así Sofi no se salta los límites de Laura.
  - El DTO de Android tiene el campo nuevo. Se avisa con `uak msg impact:PAY-037 --kind contract` antes del push.
- **Verify:** `cd server && python -m pytest -q tests/test_pagador.py tests/test_delegate.py tests/test_rules.py`
- **Next step:** test: `yo` sin respaldo → push al propio celular; `yo` con `puedePagarSolo=false` → `NECESITA_PERMISO`.

## PAY-038 · Quitar el caso 3: un QR desconocido invita a la tienda

- **Type:** feature
- **Priority:** P0
- **Estimate:** 30 min
- **Rubric / Spec:** C4 · AGENTS §1.6 (no prometer lo que no existe)
- **Depends on:** None
- **Uses contract:** PAY-008
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/PayScreen.kt, app/src/main/java/com/aura/mvp/payments/external/, app/src/test/java/com/aura/mvp/payments/external/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Si `/api/pay/scan` responde `conocido: false`, AURA Pay muestra "Esta tienda no está en AURA" y un botón para compartir el enlace de alta de AURA Negocio (`/static/negocio/`). Ya no ofrece reenviar el QR al respaldo.
  - `ExternalQrForwarder` deja de usarse desde la UI: se borra o se queda sin llamadas, con su test actualizado o retirado (no se editan tests para que pasen sin justificarlo en el PR).
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.*"`
- **Next step:** buscar dónde `PayScreen` llama a `ExternalQrForwarder` y cambiar esa rama.

## PAY-039 · Spike: MCP montado en FastAPI y funcionando en Render

- **Type:** spike
- **Priority:** P0
- **Estimate:** 30 min
- **Rubric / Spec:** C3, C5 · caso 2
- **Depends on:** None (OK del humano a `mcp`/`fastmcp` dado en chat 2026-12-09)
- **Uses contract:** None
- **Paths:** server/requirements.txt, server/app/main.py, server/app/mcp/__init__.py, server/tests/test_mcp_spike.py, docs/mcp.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - Una herramienta `ping` responde por HTTP en `/mcp` (Streamable HTTP), localmente y en el deploy de Render.
  - Un test con el cliente MCP en memoria llama a `ping`.
  - `docs/mcp.md` dice cómo conectarse con MCP Inspector. Si no se puede montar en Render en 30 min: **plan B** = las mismas funciones como herramientas normales del LLM, y en el pitch no se dice "MCP".
- **Verify:** `cd server && python -m pytest -q tests/test_mcp_spike.py`
- **Next step:** agregar la dependencia y probar `app.mount("/mcp", …)`. Las rutas se descubren solas, pero montar una app ASGI sí toca `main.py`: dejarlo dicho en el PR.

## PAY-040 · Pedidos: separar el checkout de la tienda en una función por negocio

- **Type:** feature
- **Priority:** P0
- **Estimate:** 30 min
- **Rubric / Spec:** C1 · caso 2
- **Depends on:** None
- **Uses contract:** PAY-014, PAY-024
- **Paths:** server/app/payments/pedidos.py, server/app/routers/tienda.py, server/tests/test_pedidos.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `pedidos.catalogo(negocio)`, `pedidos.buscar(texto, negocio=None)` y `pedidos.crear(negocio, items)` → `{saleId, idc, qrString, total, items, expira}`. El total se calcula con el catálogo del servidor.
  - `POST /api/tienda/checkout` sigue respondiendo igual (usa `pedidos.crear("don-pepe", …)`): `tests/test_tienda.py` pasa sin cambios.
  - Un negocio sin catálogo o un producto desconocido → error claro (404 o 422).
- **Verify:** `cd server && python -m pytest -q tests/test_pedidos.py tests/test_tienda.py`
- **Next step:** mover `PRODUCTOS` y la lógica de `checkout` a `pedidos.py`.

## PAY-041 · MCP de AURA Negocios: buscar y pedir, sin pagar

- **Type:** feature
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C3, C5 · caso 2
- **Depends on:** PAY-039, PAY-040
- **Uses contract:** PAY-040
- **Paths:** server/app/mcp/negocios.py, server/tests/test_mcp_negocios.py, docs/mcp.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - Herramientas: `listar_negocios`, `buscar_productos(texto, negocio?)`, `crear_pedido(negocio, items[{id, cantidad}])` y `estado_pedido(saleId)`. Cada una tiene una descripción en español y un esquema estricto.
  - **No hay herramienta para pagar.** `crear_pedido` no acepta precios ni montos, y su respuesta trae el `qrString` para que la app lo pague después del "sí".
  - Un test con el cliente MCP en memoria recorre buscar → crear → estado (`ABIERTO`).
- **Verify:** `cd server && python -m pytest -q tests/test_mcp_negocios.py`
- **Next step:** registrar las 4 herramientas sobre `pedidos.py`.

## PAY-042 · Asistente en el servidor: "pide X a Y" → pedido listo para confirmar

- **Type:** feature
- **Priority:** P1
- **Estimate:** 60 min
- **Rubric / Spec:** C3, C5 · caso 2
- **Depends on:** PAY-041
- **Uses contract:** PAY-041
- **Paths:** server/app/asistente/, server/app/routers/asistente.py, server/tests/test_asistente.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /api/asistente/pedido {usuario, texto}` → `{respuesta, pedido?: {saleId, qrString, negocio, items, total}}`.
  - **Por defecto es determinista:** reconoce "pide/compra/quiero <productos> a/en <negocio>" y llama a las herramientas del MCP con el cliente en memoria. El video no depende del LLM.
  - Si hay clave (`GEMINI_API_KEY` o `GROQ_API_KEY` en el entorno), un LLM elige las herramientas, con máximo 4 pasos. Si falla o no hay clave, se usa el camino determinista.
  - Nunca devuelve un pedido con un total que no venga de `pedidos.crear`.
- **Verify:** `cd server && python -m pytest -q tests/test_asistente.py`
- **Next step:** parser determinista y su test con "pide un kilo de tortillas a Don Pepe".

## PAY-043 · AURA Pay: "pide mis tortillas" → confirmar → pagar

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C4, C5 · caso 2
- **Depends on:** PAY-037, PAY-042
- **Uses contract:** PAY-037, PAY-042
- **Paths:** app/src/main/java/com/aura/mvp/payments/order/, app/src/test/java/com/aura/mvp/payments/order/, app/src/main/java/com/aura/mvp/payments/voice/PaymentsVoice.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsVoiceHandler.kt
- **Freeze-Allowed:** no
- **Acceptance:**
  - Por voz, "pide mis tortillas a Don Pepe" llama a `/api/asistente/pedido` y muestra una tarjeta: productos, total y quién paga ("Lo paga Laura" o "Lo pagas tú").
  - "Sí" llama a `POST /api/pay/scan` con el `qrString` y el `pagador`, y reusa las pantallas de espera y pagado de `PaymentFlow`. "No" cancela sin cobrar.
  - Los tests con `FakePaymentsApi` cubren el sí, el no y el `NECESITA_PERMISO`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.order.*" --tests "com.aura.mvp.payments.voice.*"`
- **Next step:** caso de uso `OrderFlow` con fakes y su test.

## PAY-044 · Demo del MCP desde un cliente externo

- **Type:** demo
- **Priority:** P2
- **Estimate:** 20 min
- **Rubric / Spec:** C5 · caso 2 · plan wave 4 (2026-12-09)
- **Depends on:** PAY-041
- **Uses contract:** PAY-041
- **Paths:** docs/mcp.md, docs/demo/mcp/
- **Freeze-Allowed:** yes
- **Acceptance:**
  - Captura o clip de MCP Inspector (o Claude Desktop) conectado a `/mcp` del deploy, buscando productos y creando un pedido.
  - Sirve para decir "cualquier asistente puede comprar en las tiendas de AURA Negocio".
- **Verify:** `test -s docs/mcp.md`
- **Next step:** conectar MCP Inspector al deploy y grabar la búsqueda.
## PAY-045 · Pay: "te quedan $X hoy" con el halo medidor

- **Type:** feature
- **Priority:** P1
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C4 · `web/DESIGN.md` §Medidor (pendiente "te quedan $X hoy")
- **Depends on:** None
- **Uses contract:** None
- **Reads:** server/app/payments/circle.py#listar, server/app/payments/rules.py#get_regla, server/app/payments/rules.py#gastado_hoy, server/app/static/aura/aura.js
- **Paths:** server/app/routers/limite.py, server/tests/test_limite.py, server/app/static/pagar/index.html, docs/contract/api.md
- **Freeze-Allowed:** no
- **Tests:** test_limite_con_regla_da_disponible, test_limite_sin_regla_da_null, test_limite_sin_respaldo_verificado_404, test_limite_resta_lo_pagado_hoy
- **Acceptance:** `GET /api/pay/limite/{usuario}` (router nuevo, se descubre solo) responde, para el primer respaldo `VERIFICADO` de `circle.listar`: `{"respaldo": nombre, "limiteDiario": float|null, "gastadoHoy": float, "disponible": float|null}`. `disponible = max(0, limiteDiario - gastadoHoy)`; sin límite, `limiteDiario` y `disponible` son `null`. Sin respaldo verificado: 404., El endpoint no expone celular ni historial (solo esos cuatro campos). Documentado en `docs/contract/api.md`., En `pagar`, si hay `limiteDiario`: arriba de la hoja de acciones se ve el medidor circular (`<div class="medidor">` + `AuraUI.medir(el, disponible/limiteDiario)`) con "Te quedan hoy · **$415** · de $500". Sin límite o si la llamada falla: no se dibuja nada (nunca un número inventado). Reemplaza la línea "X te respalda" por el medidor + el nombre., Tras un pago `PAGADO`, el texto de pagado agrega "Te quedan $X hoy" volviendo a pedir el endpoint., Capturas a 390 y 1280 px en `.uak-shots/PAY-045/` y `design-critic` SHIP.
- **Verify:** `cd server && python -m pytest -q tests/test_limite.py tests/test_rules.py tests/test_circle.py`
- **Next step:** `test_limite.py` con `circle` y `rules` en memoria; ver rojo con `uak red PAY-045`.

## PAY-046 · Android: emojis del modo Simple → íconos vectoriales

- **Type:** feature
- **Priority:** P1
- **Estimate:** 75 min
- **Rubric / Spec:** C4 · decisión del equipo 2026-12-15 "ningún emoji, todo con íconos" · set de íconos en `docs/design/variaciones-halo.html` (#ico)
- **Depends on:** None
- **Uses contract:** None
- **Reads:** app/src/main/java/com/aura/mvp/engine/simple/SimplifyPrompt.kt
- **Paths:** app/src/main/java/com/aura/mvp/engine/simple/SimpleIcons.kt, app/src/main/java/com/aura/mvp/ui/simple/SimpleComponents.kt, app/src/main/java/com/aura/mvp/ui/simple/SimpleScreenContent.kt, app/src/main/java/com/aura/mvp/presentation/AssistantOptions.kt, app/src/main/java/com/aura/mvp/presentation/MainActivity.kt, app/src/main/res/drawable/, app/src/test/java/com/aura/mvp/engine/simple/SimpleIconsTest.kt, app/src/test/java/com/aura/mvp/engine/simple/SimplifyPromptTest.kt
- **Freeze-Allowed:** no
- **Tests:** cadaClaveDelCatalogoTieneIcono, iconoDesconocidoUsaElGenerico, ningunTextoVisibleLlevaEmoji
- **Acceptance:** Una sola tarea a propósito: los 6 archivos cambian el mismo contrato (`SimpleIcons` de emoji a drawable) y se rompen entre sí si se parten., Usa `KEYS_FOR_PROMPT` tal cual: las claves no cambian., `SimpleIcons.CATALOG` pasa de `clave → emoji` a `clave → @DrawableRes` (vector drawables `ic_simple_<clave>.xml` en `res/drawable/`, trazo 2.2 en rejilla de 24, puntas redondas, como el set web). Mismas claves: el prompt y el validador no cambian. `DEFAULT_OPTION`, `DEFAULT_SCREEN` y `HELP` también son drawables., `SimpleComponents` y `SimpleScreenContent` dibujan `Icon(painterResource(...), contentDescription = null, tint = color del texto)` donde hoy hay `Text(emoji)`; el texto al lado sigue diciendo la acción., Las palomitas de texto (`"✓ "`) de `AssistantOptions.kt` y `MainActivity.kt` pasan a un ícono `ic_check` + la palabra ("Seleccionada", "Activado")., `SimplifyPromptTest` líneas 185–186 comparan emojis: cambiar esas aserciones necesita que un humano autorice el cambio de pruebas (read: `uak allow PAY-046 --tests`) antes de `done`., Prueba nueva que recorre los textos visibles del paquete `presentation` y `ui/simple` y falla si encuentra un carácter en los rangos de emoji (U+1F000–1FAFF, U+2600–27BF, U+FE0F)., Compilado y probado en teléfono o emulador: captura de una pantalla del modo Simple con íconos en `.uak-shots/PAY-046/`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.engine.simple.*" --tests "com.aura.mvp.presentation.*"`
- **Next step:** `SimpleIconsTest` con las tres pruebas en rojo; luego los 47 vectores (sacar los trazos del set web y completar los que falten).

## PAY-047 · Android: identidad Halo + Medidor en las pantallas de pagos

- **Type:** feature
- **Priority:** P1
- **Estimate:** 90 min
- **Rubric / Spec:** C4 · `web/DESIGN.md` §Dirección Halo, §Medidor y §Paleta · `docs/design/variaciones-halo.html` variación 2
- **Depends on:** PAY-048
- **Uses contract:** None
- **Reads:** server/app/static/aura/aura.css
- **Paths:** app/src/main/java/com/aura/mvp/presentation/theme/Brand.kt, app/src/main/java/com/aura/mvp/payments/ui/halo/, app/src/main/res/font/, app/src/main/java/com/aura/mvp/payments/ui/PayScreen.kt, app/src/main/java/com/aura/mvp/payments/charge/ChargeScreen.kt, app/src/main/java/com/aura/mvp/payments/order/OrderScreen.kt, app/src/test/java/com/aura/mvp/payments/ui/halo/
- **Freeze-Allowed:** no
- **Tests:** pasosMarcaHechoActualYPendiente, medidorRecortaFraccionEntreCeroYUno, brandContrasteAAA
- **Acceptance:** Una sola tarea a propósito: es la misma identidad aplicada a las tres pantallas de pagos con componentes compartidos; partirla deja pantallas con dos estilos., `res/font/` con Fraunces y Atkinson Hyperlegible (los mismos .woff2/.ttf OFL que trae PAY-048, con su licencia); `Brand.kt` expone `AuraType` (títulos y montos en Fraunces con cifras tabulares, texto en Atkinson) además de los colores, que ya están en Halo., Componentes en `payments/ui/halo/`: `HaloPasos(labels, actual)` (palomita = hecho, reloj = ahora, número = falta; descripción accesible "(hecho)/(ahora)"), `HaloMedidor(fraccion, forma = Circulo|Cuadro)` y `HaloPagado` (anillo que se cierra con palomita; sin animación si el sistema pide menos movimiento)., `PayScreen` (pagar): saludo por nombre, pasos Escanear · Respaldo · Listo, botón Pagar abajo en la zona del pulgar. `ChargeScreen` (cobrar): pasos Monto · Cobro · Pagado, medidor cuadrado con el tiempo que le queda al cobro si la API da `expira`. `OrderScreen`: mismos pasos y anillo de pagado., Sin emojis en estas pantallas; íconos vectoriales (ver PAY-046)., Prueba unitaria de contraste: cada par texto/fondo de `AuraBrand` ≥ 7:1 (fórmula WCAG 2.x)., Capturas de las tres pantallas en teléfono o emulador en `.uak-shots/PAY-047/`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.*"`
- **Next step:** pruebas de `HaloPasos` y del contraste de `AuraBrand`; luego los componentes.

## PAY-048 · Web: fuentes servidas desde el propio servidor (sin Google Fonts)

- **Type:** feature
- **Priority:** P1
- **Estimate:** 25 min
- **Rubric / Spec:** C3, C4 · `web/DESIGN.md` §Dirección Halo ("pendiente: servirlas desde `static/aura/fonts/`")
- **Depends on:** None
- **Uses contract:** None
- **Paths:** server/app/static/aura/fonts/, server/app/static/aura/aura.css, server/app/static/negocio/sw.js, server/tests/test_static_fonts.py, web/DESIGN.md
- **Freeze-Allowed:** yes
- **Tests:** test_css_no_usa_google_fonts, test_fuentes_existen_y_pesan_menos_de_200kb, test_licencia_ofl_incluida
- **Acceptance:** Descargar los archivos necesita OK humano (read: `uak decision`): Fraunces (500, 600, 500 itálica) y Atkinson Hyperlegible (400, 700) en `.woff2` con subconjunto latino, más la licencia OFL de cada una, en `server/app/static/aura/fonts/`., `aura.css` usa `@font-face` locales con `font-display: swap` y quita el `@import` de Google Fonts (que bloquea el primer pintado). Las pilas de respaldo (Georgia / system-ui) se quedan., El service worker de `negocio` precarga las fuentes; sube la versión de caché., Probado sin red (DevTools offline) después de una visita: las pantallas siguen en Fraunces/Atkinson. Capturas en `.uak-shots/PAY-048/`., `web/DESIGN.md` deja de decir "pendiente" en tipografía.
- **Verify:** `cd server && python -m pytest -q tests/test_static_fonts.py tests/test_caja.py tests/test_negocio_web.py`
- **Next step:** pedir el OK para descargar las fuentes; mientras, escribir `test_static_fonts.py` en rojo.

## PAY-049 · QA visual del rediseño: capturas en los 4 niveles + design-critic

- **Type:** integration
- **Priority:** P1
- **Estimate:** 40 min
- **Rubric / Spec:** C4 · `web/DESIGN.md` §Sin verificar
- **Depends on:** PAY-045, PAY-048
- **Uses contract:** None
- **Paths:** .uak-shots/PAY-049/, server/tests/e2e/test_rediseno_capturas.py, web/DESIGN.md
- **Freeze-Allowed:** yes
- **Tests:** test_capturas_cinco_pantallas_cuatro_niveles
- **Acceptance:** Instalar Playwright para Python en el venv del servidor (dependencia de pruebas: pedir OK humano antes, read: `uak decision`)., Playwright (movimiento reducido) contra el servidor real con datos de demo: `pagar`, `tienda`, `panel`, `caja`, `negocio` en Normal, Letra grande, Alto contraste y Sencilla, en claro y oscuro, a 390 px y 1280 px; estados de la caja (cobrar con QR, esperando, pagado, vencido). Las capturas van a `.uak-shots/PAY-049/`., Comprobado en las capturas: QR ≥ 280 px y sin recorte; ningún texto bajo 20 px; ningún emoji; nada de scroll horizontal (`scrollWidth == innerWidth`)., `design-critic` contra `web/DESIGN.md` devuelve `VERDICT: SHIP`; lo que pida se arregla aquí o queda como `followup`., `web/DESIGN.md` §Sin verificar queda al día con lo que sí se probó.
- **Verify:** `cd server && python -m pytest -q tests/e2e/test_rediseno_capturas.py`
- **Next step:** script de Playwright que recorre las pantallas con `?nivel=` y simula los estados con datos de demo.

## PAY-050 · aura.css: etiqueta de monto sin mayusculas espaciadas, color-scheme en oscuro, QR de negocio visible a 1280x720 (follow-up of PAY-048)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-048
- **Follow-up of:** PAY-048
- **Paths:** server/app/static/aura/fonts/, server/app/static/aura/aura.css, server/app/static/negocio/sw.js, server/tests/test_static_fonts.py, web/DESIGN.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - aura.css: etiqueta de monto sin mayusculas espaciadas, color-scheme en oscuro, QR de negocio visible a 1280x720
- **Verify:** `cd server && python -m pytest -q tests/test_static_fonts.py tests/test_caja.py tests/test_negocio_web.py`

## PAY-051 · pagar: estado y cifra >= 48 px; nombre del comercio en vez de don-pepe (follow-up of PAY-045)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-045
- **Follow-up of:** PAY-045
- **Paths:** server/app/routers/limite.py, server/tests/test_limite.py, server/app/static/pagar/index.html, docs/contract/api.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - pagar: estado y cifra >= 48 px; nombre del comercio en vez de don-pepe
- **Verify:** `cd server && python -m pytest -q tests/test_limite.py tests/test_rules.py tests/test_circle.py`

## PAY-052 · tienda: Agregar y Quitar como botones de contorno (follow-up of PAY-014)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-014
- **Follow-up of:** PAY-014
- **Paths:** server/app/routers/tienda.py, server/app/static/tienda/, server/tests/test_tienda.py, app/src/main/java/com/aura/mvp/payments/agent/, app/src/test/java/com/aura/mvp/payments/agent/
- **Freeze-Allowed:** no
- **Acceptance:**
  - tienda: Agregar y Quitar como botones de contorno
- **Verify:** `cd server && python -m pytest -q tests/test_tienda.py`

## PAY-053 · panel: mostrar el estado en espanol (Verificado) (follow-up of PAY-009)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-009
- **Follow-up of:** PAY-009
- **Paths:** server/app/routers/rules.py, server/app/payments/rules.py, server/app/static/panel/, server/tests/test_rules.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - panel: mostrar el estado en espanol (Verificado)
- **Verify:** `cd server && python -m pytest -q tests/test_rules.py`

## PAY-054 · GET /negocios/{id} publico sin celular ni CLABE (follow-up of PAY-024)

- **Type:** follow-up
- **Priority:** P1
- **Depends on:** PAY-024
- **Follow-up of:** PAY-024
- **Paths:** server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/tests/test_negocios.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - GET /negocios/{id} publico sin celular ni CLABE
- **Verify:** `cd server && python -m pytest -q tests/test_negocios.py tests/test_caja.py`
