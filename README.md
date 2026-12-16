<div align="center">
<h1>AURA</h1>
<h3>Un toque. AURA hace el resto.</h3>
<p>Alguien de confianza paga por ti, con sus reglas, sin que tú abras tu banco.<br>Hackatón México 2026 · CoDi con el API de <a href="https://pey.build">pey</a>.</p>
<p>
<a href="https://auraback-hackatonmexico.onrender.com/"><strong>Sitio</strong></a> ·
<a href="https://www.youtube.com/shorts/uqjARROIVMM"><strong>Video (3 min)</strong></a> ·
<a href="https://github.com/JaavRJ/aura-pay-releases/releases/download/v1.0-hackaton/AURA-Pay-1.0.apk"><strong>APK para Android</strong></a> ·
<a href="https://auraback-hackatonmexico.onrender.com/static/caja/?comercio=don-pepe"><strong>Probar la caja</strong></a>
</p>
</div>

> El servidor de demostración es gratuito y se duerme cuando nadie lo usa: la primera visita puede tardar hasta un minuto.

## Contenido

- [El problema](#el-problema)
- [Cómo funciona](#cómo-funciona)
- [Uso de CoDi y del API de pey](#uso-de-codi-y-del-api-de-pey)
- [Pedidos con un asistente (MCP)](#pedidos-con-un-asistente-mcp)
- [Seguridad](#seguridad)
- [Estructura del proyecto](#estructura-del-proyecto)
- [Correr en local](#correr-en-local)
- [Despliegue](#despliegue)
- [Estado actual](#estado-actual)
- [Qué ya existía y qué es nuevo](#qué-ya-existía-y-qué-es-nuevo)
- [Licencia](#licencia)

## El problema

Solo entre 15 % y 21 % de las personas de 60 años o más paga en digital ([ENIF](https://www.gob.mx/cms/uploads/attachment/file/813493/Boletin_IF_16_2023.pdf)), y concentran cerca de 3 de cada 10 quejas por fraude bancario ([Condusef, en El Imparcial](https://www.elimparcial.com/dinero/2026/04/13/adultos-mayores-concentran-3-de-cada-10-denuncias-bancarias-por-fraude-condusef-alerta-que-los-principales-agresores-suelen-estar-en-casa/)).

AURA resuelve el lado de **quien paga**: adultos mayores, adolescentes y personas con poca soltura tecnológica. Cualquier wallet te deja pagar; AURA deja que **alguien de confianza (tu respaldo) pague por ti**.

| Para | Producto | Qué es |
|:---|:---|:---|
| Quien paga | **AURA Pay** | App Android con voz y un modo Simple de alto contraste. También hay versión web en `/static/pagar/`. |
| Quien cobra | **AURA Negocios** | Caja con QR CoDi desde el navegador, sin terminal (`/static/caja/`, `/static/negocio/`). |
| El respaldo | **Panel** | Reglas: límite diario, máximo por pago, comercios y horario (`/static/panel/`). |

## Cómo funciona

1. **Pides el pago**, con la voz o con un toque, o escaneando el QR de la caja.
2. **Tu respaldo lo aprueba**: le llega una notificación CoDi y la acepta en la app de su propio banco.
3. **Los dos ven «¡Pagado!»**, y la tienda también.

Además:

- **Alta del respaldo:** se verifica con un cobro CoDi de $0.01 que el respaldo aprueba.
- **Venta:** «vende la bici en 1,500» genera una liga de pago y vigila el cobro.
- **Anti-fraude:** ante un «abue, deposítame», AURA manda $0.01 al contacto verdadero para comprobar que es esa persona.

```mermaid
stateDiagram-v2
    [*] --> SOLICITADO
    SOLICITADO --> ENVIADO_AL_RESPALDO : push CoDi
    ENVIADO_AL_RESPALDO --> PAGADO : webhook firmado o consulta
    ENVIADO_AL_RESPALDO --> VENCIDO : expira
    ENVIADO_AL_RESPALDO --> POR_CONCILIAR : monto distinto o pago tardío
    SOLICITADO --> RECHAZADO_POR_REGLA
```

## Uso de CoDi y del API de pey

El backend (FastAPI, `server/app/pey/`) usa:

| Llamada | Para qué |
|:---|:---|
| `POST /codi/pn` | Cobro por notificación push: alta del respaldo, pagos que aprueba y verificación de contacto |
| `POST /codi/qr` | Cobro con QR: la caja del comercio |
| `POST /payment-link/create` | Ligas de pago para ventas |
| `GET /transaction/{id}` | Consulta cuando no llega el webhook |
| Webhooks en `/webhooks/pey/{comercio}` | Firmados con Standard Webhooks; firma inválida, 401 |

Solo un webhook firmado o `GET /transaction/{id}` mueven un pago a `PAGADO`. Como pey no avisa rechazos, el servidor lleva su propio vencimiento. El contrato completo está en [docs/contract/api.md](docs/contract/api.md).

## Pedidos con un asistente (MCP)

El servidor expone MCP (Streamable HTTP) en `/mcp/` con `listar_negocios`, `buscar_productos`, `crear_pedido` y `estado_pedido`. **No existe herramienta para pagar**: `crear_pedido` no acepta precios, el total sale del catálogo del servidor y el cobro no mueve dinero hasta que alguien lo aprueba. Detalle en [docs/mcp.md](docs/mcp.md).

## Seguridad

- El modelo de lenguaje **nunca decide montos ni estados de pago**: solo entiende la intención.
- Las claves de pey viven solo en el servidor, nunca en el APK ni en el repositorio.
- AURA no opera apps bancarias: con un banco, IMSS Digital o SAT al frente, el agente no inyecta toques.
- Las acciones sensibles (pagos, borrados, cierre de sesión, permisos) piden confirmación.
- El modo Simple y la navegación envían el texto de la pantalla a un modelo en la nube.

## Estructura del proyecto

```
server/               # Backend FastAPI
├── app/pey/          # Cliente de pey y FakePey
├── app/payments/     # Estados, reglas, caja, respaldo, verificación
├── app/routers/      # API HTTP y webhooks
├── app/mcp/          # Herramientas MCP
├── app/static/       # Landing, pagar, caja, negocio, panel, tienda
└── tests/
app/src/main/java/com/aura/mvp/
├── payments/         # AURA Pay: API, escaneo, voz, pantallas
└── engine/ modes/ orchestration/ system/ ui/   # Base de AURA
scripts/              # Datos de demo y prueba del webhook
docs/                 # Contrato, despliegue, demo y entrega
```

## Correr en local

```bash
git clone https://github.com/JaavRJ/hackatonmexico_aura.git
cd hackatonmexico_aura
```

### Backend, sin cuenta de pey

Usa `FakePey`, un doble que reproduce los endpoints y manda webhooks firmados.

```bash
pip install -r server/requirements.txt    # de preferencia en un entorno virtual
python scripts/seed_demo.py --serve-fake  # servidor + datos de demo; imprime las URLs
cd server && pytest -q                    # pruebas
```

Para usar pey real, copia `server/.env.example` como `server/.env` y llena `PEY_API_KEY`, `PEY_WEBHOOK_SECRET` y `PUBLIC_BASE_URL`.

### App Android

Requiere Android Studio con AGP 8.13, JDK 17+ y un teléfono con Android 9 (API 28) o superior. Crea `local.properties` (no se sube a git):

```properties
sdk.dir=RUTA_AL_SDK_DE_ANDROID
pay.baseUrl=https://TU_SERVIDOR   # sin esta línea: http://10.0.2.2:8000 (emulador)
GROQ_API_KEY=
GEMINI_API_KEY=
```

```bash
./gradlew assembleDebug
./gradlew installDebug
./gradlew testDebugUnitTest lint
```

Después de instalar, activa el servicio de accesibilidad y permite el micrófono y «mostrar sobre otras apps».

> **AURA Pay y AURA son dos apps distintas.** Este repositorio instala AURA Pay (`com.aura.mvp.pay`). La AURA original (`com.aura.mvp`) vive en otro repositorio y ambas conviven en el mismo teléfono.

## Despliegue

El backend corre en Render con [render.yaml](render.yaml) y [server/Dockerfile](server/Dockerfile). En el plan gratuito el estado **no es durable**: se pierde con cada reinicio o suspensión. Pasos en [docs/deploy.md](docs/deploy.md); prueba del webhook en [docs/webhook-e2e.md](docs/webhook-e2e.md).

## Estado actual

- El flujo completo del backend está probado con `FakePey`.
- El 8 de diciembre de 2026 se generó y pagó un cobro real de $0.01 contra `api.pey.mx`; el repositorio no registra la confirmación de `PAGADO` por webhook.
- Las capturas y personas de la demo (Roberto, Laura, Sofi, Don Pepe) usan datos de demostración.
- Documentos de entrega: [descripción](docs/entrega/descripcion.md), [instrucciones de prueba](docs/entrega/instrucciones.md), [componentes previos](docs/entrega/componentes-previos.md) e [integrantes](docs/entrega/integrantes.md).

## Qué ya existía y qué es nuevo

- **Ya existía:** AURA, un asistente de accesibilidad para Android (desde septiembre de 2026, antes del evento). Entiende peticiones por voz, maneja apps paso a paso con la pantalla bloqueada, redibuja pantallas en modo Simple y puede usar Gemma en el teléfono. Es un componente previo declarado; ver [docs/PLAN_MODOS_AURA.md](docs/PLAN_MODOS_AURA.md) y la especificación histórica en [READMEaura.md](READMEaura.md).
- **Nuevo (desde el 14 de noviembre de 2026):** todo lo de pagos: servidor, integración con pey, respaldo y reglas, verificación de contacto, caja, panel y módulo de pagos de Android.
- **Adaptado:** la base de AURA se convirtió en AURA Pay, con voz para órdenes de pago e identidad propia.

## Licencia

Este proyecto está bajo la licencia MIT. Ver el archivo [LICENSE](LICENSE).

---

<div align="center">

**AURA** — Porque la tecnologia deberia proteger, no complicar.

*Construido con Kotlin, Jetpack Compose, y la conviccion de que los adultos mayores merecen una experiencia digital segura.*

</div>
