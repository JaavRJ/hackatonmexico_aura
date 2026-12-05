# TASKS · stateless backlog

State lives on the `claims` branch (`uak status`); this file holds only tasks. IDs are `PAY-NNN`.
Priority is `P0/P1/P2`. Type is `setup/contract/spike/feature/bug/integration/demo/docs`. Check the graph with `uak graph`.
Producto: ver `IDEA.md` y `docs/concepto-respaldo.md`. Rúbrica: C1 CoDi/pey 30 · C2 Impacto 25 · C3 Ejecución 15 · C4 UX 15 · C5 Originalidad 15.

Convenciones:
- Backend: FastAPI en `server/` (Python 3.12, `pip install -r server/requirements.txt`). Los routers en `server/app/routers/*.py` se descubren solos (no se toca `main.py`).
- Web (caja, panel, tienda demo): HTML/JS estático servido por FastAPI en `server/app/static/<feature>/`.
- Android: módulo nuevo `app/src/main/java/com/aura/mvp/payments/` dentro de AURA. Pruebas en `app/src/test/java/com/aura/mvp/payments/`.
- Claves (pey, LLM) solo en `server/.env` / `local.properties`. Nunca en el repo, el APK ni el chat.
- Sin sandbox de pey: las pruebas automáticas usan `FakePey`; los cobros reales los hace un humano con centavos.

## PAY-001 · Esqueleto del backend y dependencias de todo el proyecto

- **Type:** setup
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C3 · `docs/concepto-respaldo.md` §5
- **Depends on:** None
- **Uses contract:** None
- **Paths:** server/requirements.txt, server/pytest.ini, server/app/__init__.py, server/app/main.py, server/app/config.py, server/app/db.py, server/app/routers/__init__.py, server/app/routers/health.py, server/tests/__init__.py, server/tests/conftest.py, server/tests/test_health.py, server/.env.example, app/build.gradle.kts, gradle/libs.versions.toml, app/src/main/AndroidManifest.xml
- **Freeze-Allowed:** no
- **Acceptance:**
  - `GET /health` responde `{"ok": true}`; `main.py` monta cada router de `server/app/routers/` y sirve `server/app/static/` en `/static`.
  - `requirements.txt` incluye fastapi, uvicorn, httpx, sqlmodel, pydantic-settings, standardwebhooks, qrcode, pillow, pytest, respx.
  - `config.py` lee `PEY_API_KEY`, `PEY_WEBHOOK_SECRET`, `PEY_BASE_URL`, `PUBLIC_BASE_URL`, `DATABASE_URL` desde `.env` (con `.env.example` sin valores).
  - Android: se agrega `com.google.android.gms:play-services-code-scanner` al catálogo y a `app/build.gradle.kts`; `BuildConfig.PAY_BASE_URL` sale de `local.properties` (`pay.baseUrl`). El proyecto compila.
- **Verify:** `cd server && python -m pytest -q tests/test_health.py`
- **Next step:** crear `server/app/main.py` con FastAPI, autodiscovery de routers y `StaticFiles`.

## PAY-002 · Contrato: esquemas, estados, fixtures de pey, FakePey y DTOs de Android

- **Type:** contract
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C1, C3 · `docs/concepto-respaldo.md` §6–7
- **Depends on:** None
- **Uses contract:** None
- **Paths:** server/app/schemas/, server/app/pey/__init__.py, server/app/pey/fake.py, server/app/pey/base.py, server/tests/fixtures/, server/tests/test_schemas.py, docs/contract/api.md, app/src/main/java/com/aura/mvp/payments/api/, app/src/test/java/com/aura/mvp/payments/api/, web/DESIGN.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - Modelos Pydantic: Persona, Vinculo, Regla, Comercio, Cobro, Pago (+ enum `EstadoPago`: SOLICITADO, ENVIADO_AL_RESPALDO, PAGADO, VENCIDO, RECHAZADO_POR_REGLA, POR_CONCILIAR) y requests/responses de cada endpoint de `docs/contract/api.md`.
  - `PeyClient` abstracto en `base.py` (`create_qr`, `create_push`, `create_payment_link`, `get_transaction`) y `FakePey` que simula respuestas y emite webhooks de prueba.
  - Fixtures JSON reales de los webhooks `codi.qr.payment_received`, `codi.pn.payment_received`, `payment_link.status_updated` (campos en la raíz) y de la respuesta de `/codi/qr` (`id`, `qrString`).
  - Android: DTOs Kotlin (`kotlinx.serialization`), interfaz `PaymentsApi` y `FakePaymentsApi` para que la UI trabaje sin backend.
  - `web/DESIGN.md` provisional: paleta de AURA, tipografía ≥ 20 sp/px, contraste 7:1, estados "Esperando…" y "¡Pagado!".
- **Verify:** `cd server && python -m pytest -q tests/test_schemas.py`
- **Next step:** escribir `docs/contract/api.md` con los endpoints de IDEA §4 y luego los modelos.

## PAY-003 · Spike: cobro real de $0.01 con pey (push, QR, webhook)

- **Type:** spike
- **Priority:** P0
- **Estimate:** 30 min
- **Rubric / Spec:** C1 · `docs/concepto-respaldo.md` §11 (pruebas 1–3)
- **Depends on:** None
- **Uses contract:** None
- **Paths:** scripts/pey_probe.py, docs/spikes/pey.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - `scripts/pey_probe.py push <celular>` manda $0.01 por `/codi/pn` (lee `PEY_API_KEY` de `server/.env`, nunca la imprime) y consulta `GET /transaction/{id}` hasta PAID o timeout; `qr` crea un QR de $0.01 y lo muestra en terminal.
  - `docs/spikes/pey.md` registra: si el push llegó al banco y cuánto tardó, cómo se ve el `concept`, si un push pendiente se puede consultar por id, si `numRef` es obligatorio, qué métodos ofrece el checkout del link de pago.
  - Un humano corre el script con su clave y su celular; el agente no maneja la clave.
- **Verify:** `test -s docs/spikes/pey.md`
- **Next step:** escribir el script con httpx y pedirle al humano que lo corra.

## PAY-004 · Spike: leer QR CoDi en Android (cámara y pantalla) y leer chats de desconocidos

- **Type:** spike
- **Priority:** P0
- **Estimate:** 30 min
- **Rubric / Spec:** C3 · `docs/concepto-respaldo.md` §11 (pruebas 4–5)
- **Depends on:** None
- **Uses contract:** None
- **Paths:** docs/spikes/android-qr.md, spike-qr/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Probado en el teléfono: Google Code Scanner decodifica un QR de pey y se obtiene el `IDC` del `qrString`; un QR mostrado en pantalla se decodifica desde `takeScreenshot`.
  - Probado: el `NotificationListenerService` de AURA recibe un WhatsApp de un número que no es contacto.
  - Probado: con `android:isAccessibilityTool="true"`, ¿el banco de prueba sigue bloqueando? Resultado anotado.
  - `docs/spikes/android-qr.md` con resultados y decisión.
- **Verify:** `test -s docs/spikes/android-qr.md`
- **Next step:** generar un QR de prueba con el `qrString` de ejemplo de pey y escanearlo.

## PAY-005 · Cliente real de pey, webhooks firmados y máquina de estados

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C3 · `docs/concepto-respaldo.md` §6–7
- **Depends on:** PAY-001
- **Uses contract:** PAY-002
- **Related:** PAY-003
- **Paths:** server/app/pey/client.py, server/app/routers/webhooks.py, server/app/payments/__init__.py, server/app/payments/state.py, server/app/payments/reconcile.py, server/tests/test_webhooks.py, server/tests/test_state.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `HttpPey` implementa `PeyClient` contra `api.pey.mx` (Bearer, `numRef` siempre, `expiration` ≥ 360).
  - `POST /webhooks/pey/{comercio_id}` verifica la firma Standard Webhooks con el secreto del comercio, deduplica por `webhook-id` y `transactionId`, y mueve el `Pago` a PAGADO; firma inválida → 401.
  - Transiciones inválidas se rechazan; monto distinto o pago tardío → POR_CONCILIAR.
  - Un job de timeout pasa a VENCIDO lo que no se pagó en `expiration` + margen; `reconcile` consulta `GET /transaction/{id}`.
- **Verify:** `cd server && python -m pytest -q tests/test_webhooks.py tests/test_state.py`
- **Next step:** escribir `test_webhooks.py` con las fixtures de PAY-002 (firma válida, inválida, duplicada).

## PAY-006 · Círculo de confianza: alta del respaldo con un cobro de $0.01

- **Type:** feature
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C1, C5 · IDEA §4 paso 1
- **Depends on:** PAY-001
- **Uses contract:** PAY-002, PAY-005
- **Paths:** server/app/routers/circle.py, server/app/payments/circle.py, server/tests/test_circle.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /api/circle/invite {usuario, respaldo:{nombre, celular}}` crea el Vínculo PENDIENTE y un push de $0.01 con concepto "Alta AURA <usuario>".
  - Con el webhook de ese push el Vínculo pasa a VERIFICADO; sin pago en `expiration` → VENCIDO y se puede reintentar.
  - `GET /api/circle/{usuario}` lista respaldos con su estado.
- **Verify:** `cd server && python -m pytest -q tests/test_circle.py`
- **Next step:** test con FakePey: invitar → webhook → VERIFICADO.

## PAY-007 · Caja del comercio: cobro con QR y "Pagado" en vivo

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C4 · IDEA §4 paso 2 · `docs/concepto-respaldo.md` §4.2
- **Depends on:** PAY-001
- **Uses contract:** PAY-002, PAY-005
- **Paths:** server/app/routers/caja.py, server/app/payments/caja.py, server/app/static/caja/, server/tests/test_caja.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /api/caja/{comercio}/cobros {monto, concepto}` crea un QR (`/codi/qr`, `expiration` 360, `metadata.saleId`) y regresa `saleId`, `idc`, `qrString`.
  - La página `/static/caja/` pide el monto, dibuja el QR desde `qrString` y consulta el estado cada 2 s.
  - Cuando un pago delegado empieza para esa venta, la caja **oculta el QR** y muestra "Esperando al respaldo de <nombre>…"; al pagar, "¡Pagado!" en grande.
  - Cada comercio usa su propia credencial pey (en la demo, la del equipo).
- **Verify:** `cd server && python -m pytest -q tests/test_caja.py`
- **Next step:** endpoint de crear cobro con FakePey y su test.

## PAY-008 · Pago delegado: escanear → regla → push al respaldo → aviso

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1, C5 · IDEA §4 paso 2 · `docs/concepto-respaldo.md` §4.2
- **Depends on:** PAY-001
- **Uses contract:** PAY-002, PAY-005, PAY-009
- **Paths:** server/app/routers/pay.py, server/app/payments/delegate.py, server/tests/test_delegate.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /api/pay/scan {usuario, qrString}` extrae el `IDC`, encuentra el Cobro y aplica las reglas del respaldo.
  - Dentro de la regla: crea `/codi/pn` al respaldo con el mismo monto, concepto "<usuario> · <comercio>" y `metadata {saleId, requester}`; marca la venta "delegada" (la caja oculta el QR). Fuera de la regla: responde `necesita_permiso`.
  - `GET /api/pay/{pagoId}` devuelve el estado para el polling del celular; con el webhook pasa a PAGADO y la venta también.
  - QR desconocido → `{"conocido": false}` (lo usa el flujo de galería).
- **Verify:** `cd server && python -m pytest -q tests/test_delegate.py`
- **Next step:** test de punta a punta con FakePey: cobro de caja → scan → push → webhook → PAGADO.

## PAY-009 · Reglas del respaldo y panel web

- **Type:** feature
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C4, C5 · IDEA §4 paso 6
- **Depends on:** PAY-001
- **Uses contract:** PAY-002
- **Paths:** server/app/routers/rules.py, server/app/payments/rules.py, server/app/static/panel/, server/tests/test_rules.py
- **Freeze-Allowed:** no
- **Acceptance:**
  - `PUT /api/rules/{vinculo}` guarda límite diario, máximo por pago, comercios permitidos y horario; `rules.evaluate(pago)` regresa permitido/necesita_permiso con el motivo.
  - Panel `/static/panel/?t=<token>` (sin instalar nada): ver respaldos, fijar reglas, ver historial de pagos.
  - Test: "Sofi hasta $100/día" permite $45 y rechaza el tercer pago de $45 del día.
- **Verify:** `cd server && python -m pytest -q tests/test_rules.py`
- **Next step:** función pura `evaluate` con sus tests.

## PAY-010 · AURA Android: botón Pagar, escanear QR y pantalla de espera/pagado

- **Type:** feature
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C4, C1 · IDEA §4 paso 2
- **Depends on:** PAY-001
- **Uses contract:** PAY-002, PAY-008
- **Paths:** app/src/main/java/com/aura/mvp/payments/ui/, app/src/main/java/com/aura/mvp/payments/scan/, app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt, app/src/main/java/com/aura/mvp/presentation/MainActivity.kt, app/src/main/java/com/aura/mvp/engine/AuraContainer.kt, app/src/test/java/com/aura/mvp/payments/ui/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Botón grande **Pagar** en AURA (modo Simple y Normal) → Google Code Scanner → `POST /api/pay/scan`.
  - Pantalla "Esperando a <respaldo>…" con polling cada 2 s → "¡<Respaldo> ya pagó!" en grande y en voz alta (TTS de AURA). Vencido: "<Respaldo> no confirmó. ¿Lo intento otra vez?".
  - Funciona con `FakePaymentsApi` sin backend; con `pay.baseUrl` usa el real.
  - Contraste 7:1, tarjetas ≥ 72 dp, textos en español sin jerga.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.ui.*"`
- **Next step:** `PaymentFlowViewModel` con estados y su test sobre `FakePaymentsApi`.

## PAY-011 · AURA Android: intenciones de voz de pagos

- **Type:** feature
- **Priority:** P1
- **Estimate:** 45 min
- **Rubric / Spec:** C4 · IDEA §4 pasos 1, 3, 4
- **Depends on:** PAY-010
- **Uses contract:** PAY-002
- **Paths:** app/src/main/java/com/aura/mvp/engine/local/IntentPrompt.kt, app/src/main/java/com/aura/mvp/engine/local/GemmaIntentParser.kt, app/src/main/java/com/aura/mvp/payments/voice/, app/src/test/java/com/aura/mvp/payments/voice/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Nuevas intenciones `pagar`, `cobrar`, `vender`, `comprar`, `respaldo` con parámetros (monto, contacto, producto).
  - "mi respaldo es mi hija Laura" → alta de PAY-006; "cóbrale 150 a Juan" → PAY-012; "pide mis tortillas a Don Pepe" → PAY-014.
  - Los montos los confirma el usuario antes de enviar (el LLM no decide montos finales).
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.voice.*"`
- **Next step:** agregar ejemplos de pagos al prompt y tests del parser.

## PAY-012 · Cobrar: push directo, QR gigante y link de pago

- **Type:** feature
- **Priority:** P1
- **Estimate:** 60 min
- **Rubric / Spec:** C1 · IDEA §4 paso 4 · `docs/concepto-respaldo.md` §4.6
- **Depends on:** PAY-005
- **Uses contract:** PAY-002
- **Paths:** server/app/routers/charge.py, server/app/payments/charge.py, server/tests/test_charge.py, app/src/main/java/com/aura/mvp/payments/charge/, app/src/test/java/com/aura/mvp/payments/charge/
- **Freeze-Allowed:** no
- **Acceptance:**
  - `POST /api/charge {usuario, tipo: push|qr|link, monto, a}` crea el cobro con la cuenta del usuario-comercio.
  - Android: "Cóbrame 45" → QR a pantalla completa; al pagar, "Ya te pagaron 45" en voz alta.
  - El link usa `/payment-link/create` y reacciona a `payment_link.status_updated` PAID.
- **Verify:** `cd server && python -m pytest -q tests/test_charge.py`
- **Next step:** endpoint con los tres tipos sobre FakePey.

## PAY-013 · Protección: verificar a quien pide dinero por chat

- **Type:** feature
- **Priority:** P1
- **Estimate:** 60 min
- **Rubric / Spec:** C5, C2 · IDEA §4 paso 5 · `docs/concepto-respaldo.md` §4.5
- **Depends on:** PAY-006
- **Uses contract:** PAY-002
- **Paths:** server/app/routers/verify.py, server/app/payments/verify.py, server/tests/test_verify.py, app/src/main/java/com/aura/mvp/payments/guard/, app/src/test/java/com/aura/mvp/payments/guard/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Android: un detector sobre los chats entrantes (fuente de `ReplyCoordinator`, sin modificar sus archivos: se suscribe) marca peticiones de dinero ("deposítame", "cambié de número", montos).
  - AURA dice "Voy a comprobar que sea <nombre>" → `POST /api/verify {usuario, contacto}` → push de $0.01 **solo** a un respaldo o contacto ya verificado del círculo.
  - Pagado → "Sí era <nombre>"; vencido → "No deposites nada" + aviso al respaldo.
- **Verify:** `cd server && python -m pytest -q tests/test_verify.py`
- **Next step:** detector con frases de ejemplo y sus tests en `guard/`.

## PAY-014 · Agentes: AURA compra en la tienda en línea y toma el QR de la pantalla

- **Type:** feature
- **Priority:** P1
- **Estimate:** 60 min
- **Rubric / Spec:** C3, C5 · IDEA §4 paso 3 · `docs/concepto-respaldo.md` §4.4
- **Depends on:** PAY-008
- **Uses contract:** PAY-002, PAY-004
- **Paths:** server/app/routers/tienda.py, server/app/static/tienda/, server/tests/test_tienda.py, app/src/main/java/com/aura/mvp/payments/agent/, app/src/test/java/com/aura/mvp/payments/agent/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Tienda demo "Tiendita de Don Pepe" (`/static/tienda/`): catálogo, carrito y pago con CoDi que crea un QR con `/codi/qr` (no link, para conocer el `IDC`).
  - Android: al aparecer un QR en pantalla durante una tarea, AURA lo captura (`ScreenCapture.takeScreenshot`), lo decodifica y llama a `POST /api/pay/scan`.
  - La tarea "pide mis tortillas" usa el motor de AURA para navegar la tienda en el navegador.
- **Verify:** `cd server && python -m pytest -q tests/test_tienda.py`
- **Next step:** página de tienda con 6 productos y endpoint de checkout.

## PAY-015 · Vender: publicar y mandar link de pago por WhatsApp

- **Type:** feature
- **Priority:** P2
- **Estimate:** 45 min
- **Rubric / Spec:** C1, C5 · `docs/concepto-respaldo.md` §4.6
- **Depends on:** PAY-012
- **Uses contract:** PAY-002
- **Paths:** app/src/main/java/com/aura/mvp/payments/sell/, app/src/test/java/com/aura/mvp/payments/sell/, docs/sell.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - "Vende la bici en 1,500" → AURA crea el link (PAY-012) y lo manda por WhatsApp al comprador con su flujo de mensajes (confirmación final de AURA).
  - Al PAID: "Ya te pagaron 1,500".
  - Marketplace queda documentado como siguiente paso en `docs/sell.md`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.sell.*"`
- **Next step:** caso de uso `SellItem` con fakes.

## PAY-016 · QR de cualquier comercio: reenviar la imagen al respaldo

- **Type:** feature
- **Priority:** P2
- **Estimate:** 30 min
- **Rubric / Spec:** C2 · `docs/concepto-respaldo.md` §4.3
- **Depends on:** PAY-010
- **Uses contract:** PAY-008
- **Paths:** app/src/main/java/com/aura/mvp/payments/external/, app/src/test/java/com/aura/mvp/payments/external/
- **Freeze-Allowed:** no
- **Acceptance:**
  - Si `/api/pay/scan` responde `conocido: false`, AURA ofrece "¿Se lo mando a <respaldo>?" y comparte la imagen del QR por WhatsApp con instrucciones para cargarla desde la galería del banco.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.external.*"`
- **Next step:** generar la imagen del QR desde su contenido y compartirla con un Intent.

## PAY-017 · Backend público con HTTPS y webhook registrado en pey

- **Type:** integration
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C1, C3
- **Depends on:** PAY-005
- **Uses contract:** None
- **Paths:** render.yaml, server/Dockerfile, docs/deploy.md
- **Freeze-Allowed:** no
- **Acceptance:**
  - El backend corre en una URL pública HTTPS (Render u otra); `GET /health` responde.
  - El humano registra el webhook de la API key en el portal de pey apuntando a `/webhooks/pey/<comercio>` y pone las claves en las variables del servicio (no en el repo).
  - Un cobro real de $0.01 cambia a PAGADO en la base de producción.
- **Verify:** `test -s docs/deploy.md`
- **Next step:** Dockerfile mínimo con uvicorn y `render.yaml`.

## PAY-018 · Demo: guion, datos de demo y video plan B

- **Type:** demo
- **Priority:** P0
- **Estimate:** 60 min
- **Rubric / Spec:** C1–C5 · `docs/concepto-respaldo.md` §9
- **Depends on:** PAY-008, PAY-010
- **Uses contract:** None
- **Paths:** docs/demo/, scripts/seed_demo.py
- **Freeze-Allowed:** yes
- **Acceptance:**
  - `scripts/seed_demo.py` crea la familia (Roberto, Laura, Sofi), la tiendita y sus reglas.
  - `docs/demo/guion.md` con la historia de 3 min y qué hacer si falla cada paso.
  - Video plan B v1 grabado el 8 dic (`docs/demo/plan-b.mp4` o enlace).
- **Verify:** `test -s docs/demo/guion.md`
- **Next step:** guion a partir de IDEA §4.

## PAY-019 · Entregables del portal de pey

- **Type:** docs
- **Priority:** P0
- **Estimate:** 45 min
- **Rubric / Spec:** C1–C5 · reglas sección 10
- **Depends on:** PAY-018
- **Uses contract:** None
- **Paths:** docs/entrega/
- **Freeze-Allowed:** yes
- **Acceptance:**
  - `descripcion.md` (≤ 500 palabras, uso explícito del API de pey), `instrucciones.md` (≤ 1000 palabras, credenciales de prueba), `componentes-previos.md` (AURA desde sep 2026, licencias de terceros), `integrantes.md`.
  - Enlace al APK público y al video ≤ 3 min con un cobro CoDi completo.
- **Verify:** `test -s docs/entrega/descripcion.md`
- **Next step:** borrador de la descripción desde IDEA §1.
