# Datos de la demo: `scripts/seed_demo.py`

Habla por HTTP con endpoints publicos (`/health`, `/api/circle/*`, `/api/rules/*`, `/api/tienda/productos`, `/webhooks/pey/*`). Solo libreria estandar. Crea:

| Usuario | Respaldo | Regla del vinculo |
|---|---|---|
| `roberto` | Laura | $500/dia, $200/pago, cualquier comercio |
| `sofi` | Laura | $100/dia, $60/pago, solo `don-pepe` |
| `laura` (usuario fijo del APK, `--app-usuario`) | Laura | igual que Sofi |
| `roberto` | Juan | para la escena de verificacion |

La tiendita de Don Pepe (`don-pepe`, 6 productos) ya existe en el servidor; el script imprime sus URLs, la de la caja y un panel por vinculo (`/static/panel/?t=<vinculoId>`). Es casi idempotente: el servidor no duplica un vinculo `PENDIENTE`/`VERIFICADO`, las reglas se reescriben iguales. **Todo vive en memoria del servidor**: si se reinicia, volver a correr.

## Como elige el servidor FakePey o HttpPey
No lo elige: no hay variable de entorno. `circle`, `caja` y `charge` usan `HttpPey` (Bearer `PEY_API_KEY`, `PEY_BASE_URL`) salvo que el codigo llame `circle.set_pey(FakePey())`, `caja.set_pey_factory(...)` y `charge.set_pey_factory(...)` (asi lo hacen las pruebas). Por HTTP no se puede cambiar. Por eso, sin editar el servidor:

1. **Pey real** (recomendado el dia de la demo): `python scripts/seed_demo.py https://<host> --laura-celular <10 digitos> --wait 120`. Laura aprueba el push de $0.01 en su banco; con `--wait` el script espera. Las claves (`PEY_API_KEY`, `PEY_WEBHOOK_SECRET`) van solo en el servidor (`docs/deploy.md`).
2. **`--serve-fake`** (sin red ni pey): `python scripts/seed_demo.py --serve-fake` importa `server/app`, inyecta FakePey, levanta uvicorn en el mismo proceso (puerto `--port`, 8000), siembra y se queda corriendo. Necesita las dependencias de `server/requirements.txt`. Una "Laura simulada" aprueba cada push a los 4 s (`--auto-pay`), **menos** las verificaciones. Secreto de firma: `PEY_WEBHOOK_SECRET` del entorno si existe, si no el secreto de prueba de FakePey. Nunca se imprime.
3. **`--fake`** contra un servidor que ya use FakePey (otro proceso): firma el webhook del push de alta con `PEY_WEBHOOK_SECRET` (debe ser el del servidor) y lo manda a `/webhooks/pey/seed`. No sirve contra un servidor con HttpPey y sin credenciales (el alta responde 502).

## Probado
`--serve-fake` en este repo (Windows, Python 3.12): 4 vinculos `VERIFICADO`; `GET /api/circle/roberto` y `GET /api/panel?t=...` muestran la regla guardada; segundo seed sin duplicar; cobro de $45 en la caja + `POST /api/pay/scan` de `sofi` -> `enviado` -> `PAGADO`; cobro de $80 -> `necesita_permiso` ("Pasa del maximo por pago ($60.00)"); `POST /api/verify` a Juan -> `PENDIENTE`. **No probado**: pey real, APK, vencimiento de la verificacion (~7 min), `--fake` contra un proceso aparte (usa el mismo codigo de firma que `--serve-fake`).

## Comandos utiles en la demo
```
curl -s -X POST $B/api/caja/don-pepe/cobros -H 'content-type: application/json' -d '{"monto":45,"concepto":"Coop escuela"}'
curl -s -X POST $B/api/pay/scan -H 'content-type: application/json' -d '{"usuario":"sofi","qrString":"<qrString del cobro>"}'
curl -s -X POST $B/api/verify -H 'content-type: application/json' -d '{"usuario":"roberto","contacto":"Juan"}'
```
