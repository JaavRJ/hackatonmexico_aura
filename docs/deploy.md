# Despliegue del backend (PAY-017)

Esta guia la ejecuta el humano. El repo solo trae `server/Dockerfile`, `render.yaml` y este documento. Nadie mas crea cuentas, pone claves ni registra webhooks.

## Que hay que saber antes

- Variables reales (`server/app/config.py`, `server/.env.example`): `PEY_API_KEY`, `PEY_WEBHOOK_SECRET`, `PEY_BASE_URL` (default `https://api.pey.mx`), `PUBLIC_BASE_URL`, `DATABASE_URL`. No existen variables `PAY_*` en el servidor; `PAY_BASE_URL` es solo del APK Android.
- **El estado no es durable.** Los stores de `PagoStore`, circulo, caja y reglas viven en memoria del proceso (`server/app/payments/*`), y ademas hay un archivo SQLite dentro del contenedor (`sqlite:////srv/aura.db`). En Render free el disco es efimero: todo se pierde con cada reinicio, redeploy o suspension por inactividad (~15 min): cobros, pagos, circulo, caja y reglas. Sirve para la demo; no guardes nada que importe. Despues de dormir, el primer request tarda ~30-60 s: hagan `GET /health` antes de presentar. Para persistir hay que usar Postgres (`DATABASE_URL`) o un disco de pago; no esta hecho.
- Las claves van solo en el panel del servicio, nunca en el repo, el chat ni el APK.

## 1. Crear el servicio en Render (cuenta del humano)

Opcion A, Blueprint: Render > New > Blueprint > conecta el repo `JaavRJ/hackatonmexico_aura` > rama con `render.yaml` (main tras el merge). Render pedira los valores `sync: false`.

Opcion B, manual: New > Web Service > Runtime Docker, Dockerfile path `./server/Dockerfile`, Docker context `./server`, plan Free, Health Check Path `/health`.

## 2. Variables de entorno (panel del servicio > Environment)

| Variable | Valor |
|---|---|
| `PEY_API_KEY` | API key del portal de pey |
| `PEY_WEBHOOK_SECRET` | secreto de firma del webhook (`whsec_...`) que da pey al registrarlo |
| `PEY_BASE_URL` | `https://api.pey.mx` (ya esta en `render.yaml`) |
| `PUBLIC_BASE_URL` | URL publica del servicio, ej. `https://aura-backend.onrender.com` (sin `/` final) |
| `DATABASE_URL` | `sqlite:////srv/aura.db` (ya esta en `render.yaml`) |

Si el secreto del webhook solo aparece al registrarlo (paso 3), crea el servicio primero, registra el webhook, y luego pega `PEY_WEBHOOK_SECRET` y redeploya.

## 3. Registrar el webhook en pey

En el portal de pey, para la API key, registra:

`https://<host>/webhooks/pey/<comercio>`

`<host>` es el dominio de Render y `<comercio>` el id de comercio que usa el backend. Copia el secreto de firma a `PEY_WEBHOOK_SECRET` (paso 2) y redeploya.

## 4. Verificar

1. `curl https://<host>/health` debe devolver `{"ok":true}`.
2. Crea un cobro real de $0.01 (desde la app o `POST /api/charge`) y paga. Luego `GET /api/charge/<id>` debe pasar a `PAGADO`. Si no cambia, revisa en el panel de pey que el webhook se entrego (2xx) y que `PEY_WEBHOOK_SECRET` coincide.
3. Recuerda: un reinicio borra ese cobro.

## 5. Apuntar la app Android al backend

En `local.properties` (gitignored) en la raiz del repo:

```
pay.baseUrl=https://<host>
```

Recompila e instala el APK; se lee como `BuildConfig.PAY_BASE_URL` (default `http://10.0.2.2:8000`).

## Prueba local con Docker (opcional)

```
docker build -t aura-backend ./server
docker run --rm -p 8000:8000 aura-backend
curl http://localhost:8000/health
```
