# Contrato de la API de AURA Respaldo (PAY-002)

Fuente de verdad: `server/app/schemas/` (Pydantic). JSON en **camelCase**. Un ejemplo de cada request/response
vive en `server/tests/fixtures/api/` y lo validan Python (`tests/test_schemas.py`) y Kotlin
(`app/src/test/java/com/aura/mvp/payments/api/`). Si cambias un campo, cambia el ejemplo y avisa con
`uak msg impact:PAY-002 --kind contract`.

Dinero en pesos (`float`, 2 decimales). Fechas ISO-8601 UTC. Celulares de 10 dígitos.

## Endpoints

| Método y ruta | Request | Response | Tarea |
|---|---|---|---|
| `GET /health` | — | `{"ok": true}` | PAY-001 |
| `POST /api/circle/invite` | `CircleInviteRequest {usuario, respaldo:{nombre, celular}}` | `CircleInviteResponse {vinculoId, estado, pagoId, expira}` | PAY-006 |
| `GET /api/circle/{usuario}` | — | `CircleListResponse {usuario, respaldos:[{vinculoId, nombre, celular, estado}]}` | PAY-006 |
| `POST /api/caja/{comercio}/cobros` | `CajaCobroRequest {monto, concepto}` | `CajaCobroResponse {saleId, idc, qrString, expira}` | PAY-007 |
| `GET /api/caja/{comercio}/cobros/{saleId}` | — | `CajaCobroEstado {saleId, estado, monto, respaldo}` (polling de la caja cada 2 s) | PAY-007 |
| `POST /api/pay/scan` | `ScanRequest {usuario, qrString, conPermiso, pagador, celular}` | `ScanResponse {conocido, resultado, pagoId, monto, comercio, respaldo, motivo}` | PAY-008 |
| `GET /api/pay/{pagoId}` | — | `PagoEstadoResponse {pagoId, estado, monto, comercio, respaldo, transactionId, actualizado}` | PAY-008 |
| `GET /api/pay/limite/{usuario}` | — | `{respaldo, limiteDiario: float\|null, gastadoHoy, disponible: float\|null}` del primer respaldo `VERIFICADO`; sin límite van `null`; sin respaldo verificado 404. No expone celular ni historial | PAY-045 |
| `PUT /api/rules/{vinculo}` | `ReglaRequest {limiteDiario, maximoPorPago, comerciosPermitidos, horaInicio, horaFin}` | `ReglaResponse` (= `Regla`) | PAY-009 |
| `POST /api/charge` | `ChargeRequest {usuario, tipo: push\|qr\|link, monto, a:{nombre, celular}}` | `ChargeResponse {cobroId, tipo, estado, qrString, url, pagoId}` | PAY-012 |
| `POST /api/verify` | `VerifyRequest {usuario, contacto}` | `VerifyResponse {pagoId, estado, contacto, expira}` | PAY-013 |
| `POST /webhooks/pey/{comercioId}` | payload de pey (campos en la raíz) + cabeceras Standard Webhooks | `WebhookAck {ok, duplicado}`; firma inválida → 401 | PAY-005 |

### `POST /api/pay/scan`: tres resultados
- `resultado: "enviado"`: el QR es nuestro y cabe en la regla. Ya salió el push al respaldo (`pagoId`), y la venta
  pasa a `DELEGADO` (la caja oculta el QR).
- `resultado: "necesita_permiso"`: el QR es nuestro pero rompe una regla (`motivo`). Si quien pide acepta, se repite
  con `conPermiso: true`.
- `conocido: false`, `resultado: "desconocido"`: el IDC no es de un cobro nuestro (QR de otro comercio). Android
  ofrece reenviar la imagen (PAY-016).

**¿Quién paga?** (`pagador`, PAY-037). Por defecto `"respaldo"`: el push sale al respaldo, como antes.
- `pagador: "yo"` exige `celular` (celular propio del usuario, sin el `celular` del respaldo). El push va a ese
  número; no hay cascada de respaldos. Con respaldo verificado, si su `puedePagarSolo` es `false` (por defecto)
  responde `necesita_permiso`; solo con `puedePagarSolo: true` y dentro de los límites del respaldo se envía.
  `conPermiso` se ignora con `yo` (el respaldo no ve ese push): para pedir permiso se usa `pagador: "respaldo"`.
- Un reintento con el mismo QR no cobra dos veces: devuelve el mismo `pagoId`.

El IDC se saca con `app.schemas.pey.idc_from_qr_string()`. Un `qrString` CoDi es JSON con `IDC`; cualquier otra cosa
regresa `None`.

## Estados

**Pago** (`EstadoPago`): `SOLICITADO → ENVIADO_AL_RESPALDO → PAGADO`; también `→ VENCIDO` (timeout =
`expiration` + margen, porque pey no avisa rechazos), `→ RECHAZADO_POR_REGLA`, `→ POR_CONCILIAR` (monto distinto o
pago tardío). **Solo un webhook firmado o `GET /transaction/{id}` mueven a `PAGADO`.** La lógica de transiciones es de
PAY-005 (`server/app/payments/state.py`).

**Cobro** (`EstadoCobro`): `ABIERTO → DELEGADO → PAGADO`; `→ VENCIDO`; `→ POR_CONCILIAR` (por ejemplo, el QR original
se pagó aunque ya estaba delegado).

**Vínculo** (`EstadoVinculo`): `PENDIENTE → VERIFICADO` (webhook del push de $0.01) o `→ VENCIDO` (se puede reintentar).

## pey (`server/app/pey/`)
- `PeyClient` (`base.py`): `create_qr` (201), `create_push` (200), `create_payment_link`, `get_transaction`. Los dos
  últimos tienen esquema **UNVERIFIED** hasta PAY-003.
- `FakePey` (`fake.py`): en memoria. `pay_push`, `pay_qr` y `pay_link` regresan el webhook firmado (`body` y
  `headers`) que mandaría pey, con el secreto de prueba `TEST_WEBHOOK_SECRET`.
- Conciliación: QR por `codiQrId` (= `Cobro.idc`); push por `transactionId` (su webhook **no trae `codiId`**); link
  por `paymentLinkId`. `metadata` regresa con valores string. Nunca se concilia por `concept`.
- Requests: `numRef` siempre (`^[0-9]{1,7}$`); `expiration` del QR 0 o ≥ 360, del push ≥ 360; `concept` del QR ≤ 40.
