# Fixtures del contrato (PAY-002)

## `pey/`: payloads de pey
Están armados con los **nombres de campo y valores de ejemplo de docs.pey.mx** (openapi `2026-10-20`,
páginas *Webhooks › CoDi QR / CoDi PN / Payment link status update* y *Create QR*). **No son capturas en vivo**:
`apiKeyId`, `datePaid`, `concept` y `metadata` son valores de ejemplo. PAY-003 (spike con cobro real de $0.01)
los reemplaza por una captura real; hasta entonces trátalos como `demo_data: true`.

- `codi_qr_create_response.json`: respuesta 201 de `POST /codi/qr` (`id` = IDC, `qrString`).
- `codi_pn_create_response.json`: respuesta 200 de `POST /codi/pn` (`transactionId`, `codiId`).
- `webhook_codi_qr_payment_received.json`: el IDC llega en `codiQrId`.
- `webhook_codi_pn_payment_received.json`: **no trae `codiId`**; se concilia por `transactionId`.
- `webhook_payment_link_status_updated.json`: `status` documentado como PROCESSING/PARTIAL/PAID.

Las cabeceras `webhook-id`, `webhook-timestamp` y `webhook-signature` y el secreto `whsec_…` vienen del estándar
Standard Webhooks (pey solo documenta `webhook-id`). No hay esquema legible para `/payment-link/create` ni
`GET /transaction/{id}`: no hay fixture; sus modelos están marcados UNVERIFIED.

## `api/`: ejemplos de la API de AURA
Un JSON por request/response de `docs/contract/api.md`. Los valida `tests/test_schemas.py` y los decodifica el
test de Kotlin (`app/src/test/.../payments/api/`), así los nombres de campo no se desalinean entre Python y Android.
