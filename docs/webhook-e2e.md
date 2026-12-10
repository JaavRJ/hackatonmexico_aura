# Webhook real de pey en el deploy (PAY-031)

Las reglas del hackatón (6.2) piden generar un cobro CoDi **y reaccionar a su resultado**. En AURA, un cobro
solo pasa a `PAGADO` cuando llega el webhook firmado de pey; por eso, si el script ve `PAGADO`, el webhook funciona.

## Lo que solo puede hacer el humano (una vez)

pey no tiene API para registrar webhooks: se hace en el portal. Render y pey son cuentas del humano.

1. **Render** → servicio `aura-backend` → Environment:
   - `PEY_API_KEY` = la clave nueva (la rotada), ligada a una cuenta CoDi **activa**.
   - `PUBLIC_BASE_URL` = la URL del servicio, sin `/` final.
2. **pey** → portal.pey.mx → Desarrollador → engrane de la API key → agrega la URL
   `https://<tu-servicio>.onrender.com/webhooks/pey/aura` → "Crear Webhook" → copia el secreto que aparece.
   Una API key solo admite **un** webhook.
3. **Render** → `PEY_WEBHOOK_SECRET` = ese secreto → Save → Manual Deploy (el servicio tiene `autoDeploy: false`).

## La prueba (automática)

Desde la raíz del repo, con el `.venv` del server:

```
server/.venv/Scripts/python.exe scripts/webhook_e2e.py --base https://<tu-servicio>.onrender.com
server/.venv/Scripts/python.exe scripts/webhook_e2e.py --base https://<tu-servicio>.onrender.com --celular <10 dígitos> --live
```

1. El primero solo despierta el deploy (Render free duerme; ~60 s) y no cobra nada.
2. El segundo manda un push real de $0.01 a ese celular. Acéptalo en la app del banco.
3. El script consulta el cobro cada 5 s e imprime `OK PAGADO por webhook a los Ns`, o un `FAIL` con la causa probable.

| Síntoma | Causa probable |
|---|---|
| `health sin respuesta` 6 veces | el servicio no existe, falló el build o está suspendido |
| `POST /api/charge 5xx` / "CoDi enabled" | `PEY_API_KEY` vacía, vieja o sin cuenta CoDi activa |
| se queda en `ABIERTO` después de pagar | el webhook no llegó o la firma falló: revisa "Webhook Logs" en el portal (401 = secreto distinto) |
| `VENCIDO` | no se aceptó el push dentro de 6 min |

Nota: en Render free el estado vive en memoria; si el servicio se reinicia a media prueba, el cobro se pierde. Repite.
