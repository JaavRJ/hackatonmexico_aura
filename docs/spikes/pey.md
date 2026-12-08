# Spike PAY-003 · sonda de la API real de pey

**Estado: esperando que el humano corra el probe.** Nada de lo de abajo esta verificado; todo es **unverified**
hasta pegar la salida real. No hay resultados inventados en este documento.

## Que hace `scripts/pey_probe.py`
Sonda con `httpx` que manda el flujo minimo contra `api.pey.mx` (Bearer) y registra la forma de cada
request/response (secretos, telefono y `qrImage` redactados) en `scripts/pey_probe_out.json` (no se commitea).

| Subcomando | Llamada | Para responder |
|---|---|---|
| `push <celular>` | `POST /codi/pn` de $0.01 y luego `GET /transaction/{id}` cada 5 s hasta PAID o timeout | llega al banco, cuanto tarda, `concept`, se consulta un push pendiente por id |
| `qr` | `POST /codi/qr` de $0.01, dibuja el QR en terminal (opcional `pip install qrcode`) | forma de `qrString`, IDC, 201 |
| `link` | `POST /payment-link/create` de $0.01 | esquema real (UNVERIFIED), metodos del checkout |
| `tx <id>` | `GET /transaction/{id}` | forma real de la respuesta |

Flags: `--live` (obligatorio para cualquier llamada de red; sin el, es dry-run y solo imprime lo que mandaria),
`--sin-numref` (omite `numRef` para ver si es obligatorio), `--concept`, `--timeout`.
La clave se lee de `PEY_API_KEY` (entorno o `server/.env`), nunca se imprime. `PEY_BASE_URL` es opcional.

## Que corre el humano
Desde la raiz del repo (necesita `pip install httpx`):

```
python scripts/pey_probe.py push <tu_celular_10_digitos> --live     # acepta el cobro de $0.01 en tu banco; cronometra
python scripts/pey_probe.py push <tu_celular_10_digitos> --live --sin-numref   # el cobro puede rechazarse: es la prueba
python scripts/pey_probe.py qr --live                               # paga el QR desde un banco
python scripts/pey_probe.py link --live                             # abre la url y anota los metodos del checkout
```
Antes, un dry-run sin `--live` para revisar lo que se mandaria. Si hay webhook configurado, anota si llego
`codi.pn.payment_received` / `codi.qr.payment_received` y en cuantos segundos.

## Que pegar de vuelta
1. Contenido de `scripts/pey_probe_out.json` de cada corrida (ya sin secretos; revisalo antes de pegar).
2. A mano: ¿el push llego al banco? ¿en cuantos segundos? ¿como se vio el `concept` en el banco?
3. A mano: metodos que ofrece el checkout del link (CoDi QR, tarjeta, otros) y la url de exito/regreso.
4. A mano: ¿llego el webhook y con que campos / cabeceras?

## Preguntas abiertas vs. fixtures y `FakePey` (todo unverified)
- `numRef` obligatorio u opcional (`HttpPey` lo manda siempre como `"0"`; supuesto).
- Push pendiente consultable por `GET /transaction/{transactionId}`; esquema y valores de `status` (`PENDING`/`PAID`
  segun otros equipos) y si el 404 aplica antes de pagar (`TransactionResponse` es UNVERIFIED).
- `expiration` minimo 360 (supuesto de la doc); que pasa con un push rechazado: ¿hay webhook o solo silencio?
- `qrString` es JSON con `IDC`, y `id` de la respuesta = IDC (`idc_from_qr_string`, `QrCreateResponse`).
- `POST /payment-link/create`: campos de request/response (`PaymentLinkCreateRequest/Response` son UNVERIFIED) y
  estados del webhook `payment_link.status_updated`.
- Codigos HTTP reales (201 qr, 200 pn) y forma del error `{"error": {"message","type","requestId"}}`.
- Webhook `codi.pn.payment_received` sin `codiId` (se concilia por `transactionId`).
- Telefono con lada/10 digitos; limites de monto minimo ($0.01 aceptado?).

Cuando el humano pegue los resultados: actualizar este doc con lo observado, corregir `server/app/schemas/pey.py`
y las fixtures/`FakePey` donde difieran, y recien entonces marcar PAY-003 hecho.
