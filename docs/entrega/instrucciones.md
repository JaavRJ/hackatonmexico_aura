# Instrucciones de prueba

## Qué se puede probar
1. **Backend con FakePey (sin cuenta de pey):** reproduce el flujo completo con un doble de pey. Es lo que está verificado de punta a punta.
2. **Backend con pey real:** requiere API key y secreto de webhook de la cuenta del equipo. El 2026-12-08 se generó y pagó un cobro real de $0.01 desde el servidor desplegado; falta repetirlo para confirmar el paso a Pagado por webhook.
3. **APK Android:** [PENDIENTE: URL del APK]. Apunta al backend que se indique abajo.

## Servidor de demostración
- URL del backend desplegado: https://auraback-hackatonmexico.onrender.com
- Importante: en el plan gratuito el servidor duerme tras ~15 minutos y su estado vive en memoria (se pierde al reiniciar). Antes de probar abre `GET <host>/health`: debe responder `{"ok":true}` (puede tardar 30 a 60 segundos). Después, corre de nuevo el seed.

## Credenciales de prueba
- La app **no tiene inicio de sesión con contraseña**. El APK usa un usuario de demostración fijo (`laura` como respaldo; ver `docs/demo/seed.md`).
- Las personas de la demo (Roberto, Laura, Sofi) y el comercio (`don-pepe`) se crean con el seed, no con credenciales reales.
- Panel del respaldo: se abre con un token de la URL (`?t=`) que imprime el seed.
- Claves de pey: [PENDIENTE: el responsable entrega a los jueces, por el canal privado que indique el portal, un usuario de prueba pey y las claves de sandbox, si el portal las pide]. Nunca están en el repositorio, el APK ni este documento.

## Probar en local (sin cuentas)
1. `cd server`, crea un entorno virtual e instala `pip install -r requirements.txt`.
2. Desde la raíz del repo: `python scripts/seed_demo.py --serve-fake`. Levanta el servidor con FakePey, siembra la familia, la tiendita y las reglas, e imprime las URLs de la caja, la tienda y el panel.
3. Para correr las pruebas: `cd server` y `pytest -q`.

## Recorrido sugerido (≈ 3 min)
Guion completo: `docs/demo/guion.md`. Plan B: `docs/demo/plan-b.md`.
1. **Alta del respaldo:** Roberto invita a Laura. Estado `VERIFICADO` en `GET /api/circle/roberto`. Con FakePey el push se aprueba solo; con pey real, Laura lo aprueba en su banco.
2. **Pago de Sofi:** abre la caja (`/static/caja/?comercio=don-pepe`), escanea el QR con la app (o `POST /api/pay/scan`). La caja muestra "Esperando al respaldo"; al aprobar, "Pagado".
3. **Regla:** un cobro de $80 en don-pepe supera el máximo de $60 y pide permiso.
4. **Venta:** `POST /api/charge` con `tipo=link` crea un link; al llegar el webhook pasa a `PAGADO`.
5. **Verificación de contacto:** `POST /api/verify` envía $0.01 a "Juan". Si nadie aprueba, vence y AURA avisa "No deposites nada". Con pey real el vencimiento tarda unos 7 minutos.

## Limitaciones conocidas
- La captura del QR por voz en la tienda en línea (escena 3) está marcada como sin verificar con el APK.
- Los datos de demostración son ficticios (`demo_data`). Los montos reales de la demo son de $0.01 a $1.
- El estado no es durable; no guardes información que importe.
