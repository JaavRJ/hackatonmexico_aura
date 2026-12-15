# DECISIONS

Coordination decisions on the claims branch.
Why: a reversible option after 15 min keeps work moving.
- 1796429612 | plan | JaavRJ/JaavRJ | tasks added: PAY-020 | Why: backlog without PR (Plan-Channel: claims)
- 1796430788 | PAY-001 | deps fijadas ==; static_dir inyectable | Why: drift de FastAPI; static/ pertenece a PAY-007/009
- 1796432238 | PAY-002 | rama apilada sobre feat/pay-001; fixtures desde docs.pey.mx, no capturas | Why: PAY-002 necesita el esqueleto de server; PAY-003 captura los reales
- 1796437603 | PAY-002 | fixtures desde docs.pey.mx | Why: sin captura real hasta PAY-003
- 1796688748 | PAY-021 | follow-up of PAY-010 by lead: Conectar en AURA la voz de pagos (PAY-011), Cobrar (PAY-012), Vender (PAY-015), QR desconocido a respaldo (PAY-016) y tienda (PAY-014) | Why: same Paths, no scope change
- 1796689807 | PAY-022 | follow-up of PAY-011 by lead: Parser de voz de pagos: no robar comandos normales (respaldo de fotos, pagar la luz, cobro de la luz, vender en Facebook) | Why: same Paths, no scope change
- 1796706167 | PAY-023 | follow-up of PAY-014 by lead: Decodificador QR con zxing-core (dependencia aprobada por el humano en chat) y conectar ScreenQrPayAgent en AURA | Why: same Paths, no scope change
- 1796760966 | plan | JaavRJ/JaavRJ | tasks added: PAY-024 PAY-025 PAY-026 PAY-027 PAY-028 PAY-029 PAY-030 | Why: backlog without PR (Plan-Channel: claims)
- 1796761022 | plan --amend | JaavRJ/JaavRJ | amended: PAY-024 Paths: server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/app/schemas/negocios.py, server/tests/test_negocios.py → server/app/payments/negocios.py, server/app/payments/db.py, server/app/routers/negocios.py, server/app/payments/caja.py, server/tests/test_negocios.py; PAY-025 PAY-026 PAY-027 Paths: app/src/main/java/com/aura/mvp/payments/ui/RoleScreen.kt, app/src/main/java/com/aura/mvp/payments/ui/RolePrefs.kt, app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt, app/src/test/java/com/aura/mvp/payments/ui/RolePrefsTest.kt → app/src/main/java/com/aura/mvp/payments/ui/RoleScreen.kt, app/src/main/java/com/aura/mvp/payments/ui/RolePrefs.kt, app/src/test/java/com/aura/mvp/payments/ui/RolePrefsTest.kt; PAY-028 PAY-029 PAY-030 | Why: scope or criteria fixed before review
- 1796762025 | PAY-003 | no uak done: falta la corrida real del humano | Why: PAY-003 exige que el humano use su clave
- 1796763888 | deadline decision/PAY-029-1796762219/1796763119 | BLOCKED_OTHER_TASK | Option: agregar jsQR (Apache-2.0) en server/app/static/pagar/vendor/; Why: OK del humano en chat 2026-12-08; Safari iOS sin BarcodeDetector; no money, accounts, publishing or scope expansion.
- 1796764327 | plan | JaavRJ/JaavRJ | tasks added: PAY-031 | Why: backlog without PR (Plan-Channel: claims)
- 1796764453 | plan --amend | JaavRJ/JaavRJ | amended: PAY-031 | Why: scope or criteria fixed before review
- 1796767244 | PAY-032 | follow-up of PAY-026 by reviewer-1: Rechazo seguro: POST /api/circle/pago/{id}/rechazo con auth y confirmado/cancelado en pey antes de avanzar al siguiente respaldo (nunca dos push vivos) | Why: same Paths, no scope change
- 1796767265 | PAY-033 | follow-up of PAY-021 by reviewer-1: Cablear AURA Pay: usuario de pagos desde RolePrefs.celular (adiós laura), RoleScreen al primer uso y desde ajustes, TutorScreen en la navegación del rol tutor | Why: same Paths, no scope change
- 1796767290 | PAY-034 | follow-up of PAY-024 by reviewer-1: Conectar rules.set_registro_lookup al registro de negocios y que la base por defecto no ensucie server/data en tests | Why: same Paths, no scope change
- 1796767308 | PAY-035 | follow-up of PAY-029 by reviewer-1: Íconos PNG (180/192/512) para iOS en la web de pagar | Why: same Paths, no scope change
- 1796768840 | PAY-036 | follow-up of PAY-002 by jaavrj-1: Webhook real de pey: metadata trae números y objetos (422 evento desconocido) | Why: same Paths, no scope change
- 1796867094 | plan --amend | JaavRJ/JaavRJ | amended: PAY-030 Paths: docs/entrega/, docs/demo/ → docs/entrega/, docs/demo/, IDEA.md; | Why: scope or criteria fixed before review
- 1796867093 | plan | JaavRJ/JaavRJ | tasks added: PAY-037 PAY-038 PAY-039 PAY-040 PAY-041 PAY-042 PAY-043 PAY-044 | Why: backlog without PR (Plan-Channel: claims)
- 1797039930 | PAY-040 | checkout reusa caja.crear_cobro; total desde catalogo del servidor | Why: tests de tienda sin cambios
- 1797040058 | PAY-038 | Borrar ExternalQrForwarder entero (sin llamadas) y retirar su prueba de mensajes | Why: Spec: se borra o se queda sin llamadas; PaymentFlow.kt fuera de Paths, se deja CodigoAjeno
- 1797040495 | PAY-039 | sin DNS rebinding check; lifespan reconstruye FastMCP por arranque; mcp==1.30.0 | Why: TestClient reutiliza app; Host de Render/testserver
- 1797091674 | plan --amend | JaavRJ/JaavRJ | amended: PAY-037 Paths: server/app/schemas/api.py, server/app/payments/delegate.py, server/app/payments/rules.py, server/tests/test_pagador.py, app/src/main/java/com/aura/mvp/payments/api/PaymentsDtos.kt → server/app/schemas/api.py, server/app/payments/delegate.py, server/app/payments/rules.py, server/tests/test_pagador.py, app/src/main/java/com/aura/mvp/payments/api/PaymentsDtos.kt, server/app/routers/pay.py, server/tests/fixtures/api/scan_request.json, docs/contract/api.md; | Why: scope or criteria fixed before review
- 1797092202 | deadline lease/PAY-037/1797042281 | REQUIRES_RECOVERY | Claim kept; read the summary and use release --expired --read-summary. No work is deleted.
- 1797286050 | PAY-038 | texto: Invitar a esta tienda a AURA | Why: lo lee quien paga, no la tienda
- 1797288476 | PAY-041 | registrar() desde app/mcp/__init__.py | Why: FastMCP se reconstruye en cada lifespan
- 1797288608 | allow | JaavRJ | test change: PAY-038 | Why: prueba del reenviador borrado, como pide el criterio
- 1797288804 | plan --amend | JaavRJ/JaavRJ | amended: PAY-041 Paths: server/app/mcp/negocios.py, server/tests/test_mcp_negocios.py, docs/mcp.md → server/app/mcp/negocios.py, server/tests/test_mcp_negocios.py, docs/mcp.md, server/app/mcp/__init__.py; PAY-043 Paths: app/src/main/java/com/aura/mvp/payments/order/, app/src/test/java/com/aura/mvp/payments/order/, app/src/main/java/com/aura/mvp/payments/voice/PaymentsVoice.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsVoiceHandler.kt → app/src/main/java/com/aura/mvp/payments/order/, app/src/test/java/com/aura/mvp/payments/order/, app/src/main/java/com/aura/mvp/payments/voice/PaymentsVoice.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsVoiceHandler.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentFlow.kt, app/src/main/java/com/aura/mvp/payments/ui/PaymentsRequestHost.kt; | Why: scope or criteria fixed before review
- 1797289396 | PAY-042 | respuesta del pedido se arma en código, no la escribe el LLM | Why: no inventar totales
- 1797291285 | PAY-041 | allowlist Host + MCP_TOKEN; remoto sin token=401 | Why: nota de javi-1
- 1797292109 | deadline lease/PAY-042/1797292096 | REQUIRES_RECOVERY | Claim kept; read the summary and use release --expired --read-summary. No work is deleted.
- 1797350920 | plan | JaavRJ/JaavRJ | tasks added: PAY-045 PAY-046 PAY-047 PAY-048 PAY-049 | Why: backlog without PR (Plan-Channel: claims)
- 1797364353 | allow | JaavRJ | test change: PAY-046 | Why: emojis a drawables
- 1797364385 | deadline decision/PAY-048-1797362760/1797363660 | BLOCKED_OTHER_TASK | Option: descargar Fraunces (500,600,500 italica) y Atkinson Hyperlegible (400,700) .woff2 latino + licencia OFL, de fuente oficial, a server/app/static/aura/fonts/; Why: PAY-048 pide fuentes locales sin Google Fonts; descargar archivos requiere OK humano; no money, accounts, publishing or scope expansion.
- 1797371616 | PAY-050 | follow-up of PAY-048 by jaavrj-1: aura.css: etiqueta de monto sin mayusculas espaciadas, color-scheme en oscuro, QR de negocio visible a 1280x720 | Why: same Paths, no scope change
