# AURA Respaldo: especificación del concepto

> **Un toque para pagar, un toque para cobrar. AURA hace todo lo demás.**
> Integra las cinco ideas elegidas de [mapa-ideas.md](mapa-ideas.md): 1 Protección, 7 Agentes, 10 Corresponsal, 11 Publica y cobra, 17 Rutinas.
> Nombre de trabajo: "AURA Respaldo" (pendiente de decidir).

---

## 1. Problema y personas

La transición a los pagos digitales ya empezó: está la nueva ley, Banxico homologó las apps bancarias y los apoyos sociales se están pasando a lo digital (ver [cliente.md](cliente.md)). Quien no tiene tarjeta, banca móvil o soltura con la tecnología se queda fuera, aunque traiga celular. Ese mismo grupo es el blanco favorito del fraude.

| Persona | Situación | Qué necesita |
|---|---|---|
| **Don Roberto**, 72 años | Tiene celular y cuenta, pero no sabe usar la app del banco y le da miedo | Pagar y cobrar sin aprender apps, y que nadie lo estafe |
| **Sofi**, 13 años | Trae celular, no tiene cuenta ni dinero | Pagar en la cooperativa o la papelería con permiso de su mamá |
| **Laura**, 40 años (respaldo) | Hija de Roberto y mamá de Sofi; usa su banco sin problema | Pagar por ellos con un toque, con límites, sin llamadas ni capturas de pantalla |
| **Don Pepe** (comercio) | Tiendita; cobra casi todo en efectivo | Cobrar con CoDi y saber al instante que ya le pagaron |

## 2. Principios

1. **Un toque.** Pagar o cobrar es un botón o una frase. Lo demás lo resuelve AURA.
2. **AURA nunca toca un banco.** Hace todo lo de antes del pago (comprar, verificar, decidir quién paga, armar el cobro) y lo de después (confirmar). El toque final en el banco lo da quien paga, en su celular y sin AURA. Así el bloqueo de accesibilidad de los bancos deja de importar.
3. **La verdad la da el banco.** Algo cuenta como pagado solo con un webhook firmado de pey o con una consulta a la API. Nunca por lo que diga una pantalla.
4. **El círculo de confianza.** Solo paga o recibe quien fue dado de alta y verificado.
5. **Lenguaje de todos los días.** AURA dice "Laura ya pagó tus tortillas", nunca "transacción PAID".

## 3. Cómo encajan las cinco ideas

```
PAGAR  ──────────────────────────────────────────────────────────────────
 Entrada: escanea un QR · aparece un QR en pantalla · "cómprame X" · un mensaje pide dinero
   │
   ├─ 7 AGENTES      "cómprame X": AURA navega la tienda/app hasta el pago,
   │                 elige CoDi y captura el QR que aparece en pantalla.
   ├─ 1 PROTECCIÓN   ¿El cobro es de un comercio conocido? ¿Quien pide dinero
   │                 es quien dice ser? (verificación con $0.01)
   ├─ 17 RUTINAS     ¿Hay regla? ("Sofi: hasta $100/día, cooperativa y papelería")
   │                 → se resuelve sin preguntar. Si no, AURA pregunta una vez y
   │                   ofrece guardar la regla.
   └─ 10 CORRESPONSAL ¿Quién paga? La persona misma, o su respaldo (familiar
                     o tiendita, que recibe el efectivo después). El respaldo
                     recibe el cobro en su banco y lo aprueba con un toque.
 Salida: webhook → "¡Pagado!" en grande y en voz alta, en ambos celulares

COBRAR ──────────────────────────────────────────────────────────────────
 Entrada: "cóbrale 150 a Juan" · "vende la bici en 1,500"
   ├─ 11 PUBLICA Y COBRA AURA publica (WhatsApp, Marketplace) y genera un
   │                     push, QR o link de pey.
   ├─ 1 PROTECCIÓN       Verifica al comprador antes de entregar.
   └─ 17 RUTINAS         Cobros que se repiten (renta, clases, tanda) salen solos.
 Salida: webhook → "Juan ya te pagó 150"
```

## 4. Flujos detallados

### 4.1 Alta del círculo (1 Protección)
1. Roberto: "Mi respaldo es mi hija Laura" → AURA toma el contacto (nombre + celular de 10 dígitos).
2. El backend manda un **push CoDi de $0.01** al celular de Laura con el concepto "Alta AURA Roberto".
3. Laura lo aprueba en su banco → llega el webhook → **queda verificada**: es la dueña real de ese número y tiene CoDi activo.
4. Laura recibe un enlace web (sin instalar nada) para fijar reglas: límites por día, por persona y por comercio.

Si no lo aprueba en `expiration` (mínimo 360 s): AURA dice "Laura no confirmó; hay que intentarlo de nuevo".

### 4.2 Pago delegado en un comercio con caja AURA (10 + 17)
1. La caja de Don Pepe crea el cobro: `POST /codi/qr` (`amount`, `concept`, `numRef`, `metadata.saleId`, `expiration`) → pey regresa `id` (IDC de Banxico) y `qrString`.
2. Sofi toca **Pagar** → escanea el QR. El QR **solo contiene el `IDC`**; el monto vive en el servidor.
3. AURA manda el `IDC` al backend → lo encuentra (lo creamos nosotros) → sabe el comercio, el monto y la venta.
4. Reglas: ¿Sofi puede gastar $45 en este comercio hoy?
   - Sí → `POST /codi/pn` al celular de Laura (`amount: 45`, `concept: "Sofi · Coop. Escuela"`, `metadata: {saleId, requester}`).
   - No → AURA le pregunta a Sofi si le pide permiso a mamá (la misma petición con aviso de "fuera de regla").
5. **Evitar el doble pago:** en cuanto arranca el pago delegado, la caja **oculta el QR** y muestra "Esperando al respaldo de Sofi…". Un QR de pey se puede pagar varias veces hasta que vence y no hay forma de cancelarlo ni reembolsarlo, así que la caja crea sus QR con `expiration` corto (360 s, el mínimo).
6. Laura recibe un **aviso con contexto** desde el backend ("Sofi te pide $45 para la Cooperativa Escuela"), por FCM o SMS. Así entiende el cobro aunque pey recorte el concepto. En el caso de Don Roberto (adulto), AURA puede mandarlo además por WhatsApp. Con Sofi no, porque WhatsApp exige 13 años o más.
7. Laura aprueba en su banco → webhook `codi.pn.payment_received` → la venta pasa a `PAGADA` → la caja de Don Pepe muestra "Pagado" y AURA de Sofi dice "¡Mamá ya pagó!".
8. Si el QR original se llegara a pagar (por ejemplo, alguien lo escaneó antes de que se ocultara), cae en `POR_CONCILIAR` y la caja lo marca para revisión.

### 4.3 Pago delegado con un QR de cualquier comercio (sin caja AURA)
1. Roberto escanea un QR CoDi de otro banco o comercio → AURA lee el `IDC`, pero no puede saber el monto (no es nuestro).
2. AURA manda **la imagen del QR** a Laura por WhatsApp: "Papá necesita que pagues este cobro en la tienda".
3. Laura lo carga **desde la galería** de su banco (BBVA, HSBC, Banorte, Citibanamex y Bx+ lo permiten) y paga.
4. Sin webhook: Laura responde "listo" y AURA se lo dice a Roberto. Funciona en cualquier lugar, con menos garantías.

### 4.4 Compra hecha por AURA (7 Agentes)
1. Roberto: "Pide mis tortillas y el refresco a la tiendita de Don Pepe".
2. AURA abre la **tienda en línea** (web o app), arma el pedido y en el pago elige **CoDi**.
3. Aparece un QR en pantalla → AURA lo **captura** (`takeScreenshot`, ya existe en `ScreenCapture.kt`) y lo decodifica.
4. A partir de ahí es el flujo 4.2 (si la tienda usa pey) o el 4.3 (si no).

**Por qué funciona con cualquier tienda:** AURA no se integra con la tienda; solo necesita que la tienda ofrezca CoDi. Para la demo, la tiendita de Don Pepe en línea usa pey: el comercio es ficticio y el cobro es real.

**Decisión: la tienda demo cobra con `POST /codi/qr`, no con link de pago.** Si usara un link, el QR del checkout lo genera pey en su página y nunca conocemos su `IDC`: el backend no lo reconocería y caeríamos en el flujo débil 4.3, sin webhook. Con `/codi/qr` el QR es nuestro y el flujo es el 4.2 completo. El link de pago se queda para vender (4.6), donde el comprador es un tercero que sí sabe pagar.

Descartado: recargas o servicios que solo aceptan tarjeta, porque la compra no pasaría por CoDi.

### 4.5 Verificar a quien pide dinero (1 Protección)
1. Llega un WhatsApp: "Abue, soy Juan, cambié de número, deposítame 5,000". AURA ya lee notificaciones de chat (`ReplyCoordinator`).
2. El clasificador detecta la petición de dinero → AURA: "Alguien dice ser Juan y te pide dinero. Voy a comprobar que sea él."
3. Push de $0.01 al número **guardado** de Juan (no al nuevo) → si lo aprueba, "Sí era Juan"; si no, "Juan no confirmó. No deposites nada. Ya le avisé a Laura."

### 4.6 Cobrar y vender (11 Publica y cobra + 17)
- **Cobro directo:** "Cóbrale 150 a Juan" → push al celular de Juan → webhook → "Juan ya te pagó 150".
- **Cobro en persona:** "Cóbrame 45" → QR a pantalla completa (modo Simple) → webhook.
- **Vender:** "Vende la bici en 1,500" → AURA toma la foto, publica (WhatsApp Estados o Marketplace) y, cuando un comprador escribe, le responde con un **link de pago** de pey → webhook `payment_link.status_updated` (`PAID`).
- **Rutina:** "Cada lunes cóbrale la renta a Pedro" → se manda solo y avisa cuando entra.

## 5. Arquitectura

```
┌───────────────────── Celular de quien pide (AURA, Android) ─────────────────────┐
│ Voz / botones Pagar·Cobrar · Modo Simple                                         │
│ Nuevo: escáner QR (Google Code Scanner, sin permiso de cámara)                    │
│        captura de QR en pantalla (ScreenCapture.takeScreenshot)                   │
│        intenciones nuevas: pagar, cobrar, vender, comprar, verificar              │
│ Reutiliza: AccessibilityService (operar tiendas, WhatsApp, Marketplace),          │
│            NotificationListener + ReplyCoordinator (leer chats), tarjeta de       │
│            familiar, voz, Gemma/nube                                              │
│ Avisos del backend: FCM (o polling corto como respaldo)                           │
└───────────────┬──────────────────────────────────────────────────────────────────┘
                │ HTTPS (token por dispositivo)
┌───────────────▼────────────── Backend AURA Respaldo ─────────────────────────────┐
│ API key de pey de cada comercio (cifrada) · /webhooks/pey/{comercio} (dedupe)     │
│ Máquina de estados de pagos · Reglas · Círculo · Conciliación (GET /transaction)  │
│ Timeouts por expiration (pey no avisa rechazo/vencimiento)                        │
└──────┬─────────────────────────┬──────────────────────────────┬──────────────────┘
       │                         │                              │
┌──────▼─────┐   ┌───────────────▼──────────────┐   ┌───────────▼────────────────┐
│  pey API   │   │ Caja AURA (web, comercio)    │   │ Panel del respaldo (web)   │
│ codi/qr    │   │ monto → QR → "Pagado"        │   │ reglas, historial, alta    │
│ codi/pn    │   │ + tienda en línea demo       │   │ (sin instalar app)         │
│ payment-   │   └──────────────────────────────┘   └────────────────────────────┘
│ link       │
└────────────┘
```

**Stack sugerido para el backend:** FastAPI + SQLite/Postgres, desplegado en Render o Railway con HTTPS público para el webhook (es el mismo camino que siguió Abarpay). Es la decisión que queda por confirmar.

## 6. Modelo de datos (mínimo)

| Entidad | Campos clave |
|---|---|
| `Persona` | id, nombre, celular, rol (usuario/respaldo/comercio), dispositivo (token FCM) |
| `Vinculo` (círculo) | usuario → respaldo, estado (pendiente/verificado), verificadoCon (transactionId $0.01) |
| `Regla` | vínculo, límite diario, monto máximo por pago, comercios permitidos, horario |
| `Comercio` | id, nombre, tipo (caja AURA / externo) |
| `Cobro` (lo que pide el comercio) | IDC o paymentLinkId, monto, comercio, saleId, estado |
| `Pago` (la petición de pagar) | id, quien pide, quien paga, cobro, `codiId`/`transactionId` del push, **estado**, timestamps |
| `EventoWebhook` | webhook-id (dedupe), tipo, payload, procesado |

**Estados de `Pago`:** `SOLICITADO → ENVIADO_AL_RESPALDO → PAGADO` · `→ VENCIDO` (por timeout) · `→ RECHAZADO_POR_REGLA` · `→ POR_CONCILIAR` (monto distinto o pago tardío). Solo un webhook firmado o `GET /transaction/{id}` mueven a `PAGADO`.

## 7. Integración con pey (decisiones)

| Tema | Decisión |
|---|---|
| Crear QR | `POST /codi/qr` con `numRef` **siempre** (sin él, el banco rechaza según otros equipos), `expiration` ≥ 360, `metadata` con ids propios. Usar `qrString` y dibujar el QR del lado cliente (más rápido que `generateImage`) |
| Reconocer un QR escaneado | Decodificar `qrString` → `IDC` → buscarlo en nuestra base |
| Push al respaldo | `POST /codi/pn` (`phoneNumber` de 10 dígitos, `amount` ≤ 1,000,000, `concept` corto, `metadata`) → guardar `transactionId` y `codiId` |
| Confirmar | Webhook `codi.pn.payment_received` / `codi.qr.payment_received` / `payment_link.status_updated`; verificar la firma; dedupe por `webhook-id` y `transactionId` |
| Respaldo de confirmación | `GET /transaction/{id}` (estados PENDING/PAID) cuando el webhook tarda |
| Rechazo o vencimiento | No hay evento ni endpoint de cancelación → timeout propio = `expiration` + margen |
| Conciliar | Por ids y `metadata`, **nunca por `concept`** (pey lo sanea) |
| Dinero | **Cada comercio cobra con su propia cuenta pey** (sus credenciales, su CLABE). La caja AURA es un punto de venta que integra el API del comercio; AURA **nunca concentra dinero de terceros** (ver sección 8). En la demo, la tiendita es del propio equipo, que es el titular de las credenciales |
| Webhooks | Uno por API key → `/webhooks/pey/{comercioId}`, verificado con el secreto de ese comercio |

## 8. Seguridad, privacidad y reglas

- API key solo en el backend y en `.env`; nunca en el APK ni en el repo.
- AURA no lee ni opera apps bancarias (lista `SENSITIVE_PACKAGES`).
- Datos mínimos: nombre, celular y montos. Nada de saldos ni de datos bancarios del respaldo.
- Menores: Sofi no tiene cuenta ni maneja dinero; paga un adulto verificado con sus propios límites.
- AURA se declara como componente previo; todo lo de pagos es trabajo nuevo.

### Cumplimiento de las reglas del hackatón (sección 7, leída el 4 dic 2026)

| Regla | Riesgo para este diseño | Cómo lo cumplimos |
|---|---|---|
| **Cobros a favor de terceros / agregación**: "no se permite la concentración de pagos" | Una caja donde muchos comercios cobran a **nuestra** CLABE sería concentración | Cada comercio usa **su propia** cuenta pey; el dinero va directo a su CLABE. En la demo, el comercio es el equipo |
| **7.3(c)**: no "generar cobros a favor de cuentas que no sean del titular de las Credenciales" | El mismo | Cada cobro sale con las credenciales del comercio que cobra |
| **7.4**: no revender el acceso al API ni competir con él; **sí** "puntos de venta, sistemas de gestión… cualquier producto propio que integre el API" | Ofrecer la caja a terceros podría verse como revender el acceso | Es un punto de venta: cada comercio trae su propia cuenta pey; no generamos cobros por ellos con nuestras credenciales |
| **7.3(a)**: no engañar al pagador sobre quién cobra, cuánto y por qué | El push le llega a Laura, que no está comprando | El concepto dice quién cobra y para quién ("Coop. Escuela · Sofi"), y el aviso con contexto llega antes |
| **7.3(b)**: no mandar cobros masivos no solicitados ni phishing | La verificación de $0.01 a "Juan" | Solo se verifica a quien ya está en el círculo y aceptó al darse de alta. Nunca a números desconocidos |
| **Transmisión de dinero / remesas**: requiere autorización | "Alguien paga por ti" podría parecer transmisión de dinero | El respaldo le paga **al comercio**, no a la persona; AURA no recibe ni reenvía dinero |
| **8.2**: producción requiere persona moral o física con actividad empresarial y CLABE propia | — | Revisar quién del equipo será el titular |

**Acción recomendada antes del 15 dic (cierre de postulación):** escribir a **legal@pey.mx** (sección 7.7, zonas grises) describiendo el pago delegado y la caja con credenciales propias de cada comercio. Su respuesta por escrito es vinculante para el proyecto. Si responden que hace falta autorización, hay que declararlo en la postulación (sección 5.6): no declararlo es causa de descalificación.

## 9. Demo (3 min)

| Tiempo | Escena | Ideas | pey |
|---|---|---|---|
| 0:00 | Problema: "sin efectivo, ¿qué pasa con quien no sabe o no tiene banco?" | — | — |
| 0:20 | Roberto da de alta a Laura → $0.01 → "Laura verificada" | 1 | push + webhook |
| 0:45 | Sofi escanea en la caja de Don Pepe → regla → push a Laura → "¡Mamá ya pagó!" en ambos celulares | 10, 17 | QR + push + webhook |
| 1:30 | "Pide mis tortillas" → AURA compra en la tienda en línea → capta el QR → Laura paga | 7, 10 | QR + push |
| 2:10 | "Vende la bici" → link → el comprador paga → "Ya te pagaron" | 11 | link + webhook |
| 2:35 | "Abue, soy Juan…" → verificación → "No deposites nada" | 1 | push |
| 2:55 | Cierre: "Un toque. AURA hace el resto." | — | — |

Plan B: video grabado de la misma historia (el kit ya agenda el "plan-B video" para el martes 8 dic).

## 10. Orden de construcción en 8 días

**Las cinco ideas entran a la demo.** P0/P1/P2 es el **orden en que se construyen**, no lo que se recorta. Cada pieza tiene una versión mínima que llega a la historia de la sección 9; lo que sube de prioridad es qué tan pulida queda.

| Orden | Pieza | Notas |
|---|---|---|
| P0 | Backend + webhooks + estados + timeouts | Todo depende de esto |
| P0 | Caja AURA web (QR + "Pagado" en vivo) | Pequeña |
| P0 | Alta de respaldo con $0.01 (1) | Reutiliza el push |
| P0 | Pagar: escanear → backend → push al respaldo → aviso (10) | El corazón de la demo |
| P0 | Reglas simples (17) | Límite diario + comercio |
| P1 | Cobrar directo y QR gigante (11) | Fácil sobre P0 |
| P1 | Verificar a quien pide dinero (1) | Detección en chat + push |
| P1 | Compra por AURA con captura de QR (7) | Tienda demo con pey |
| P2 | Vender con link en Marketplace (11) | Versión mínima: link de pey por WhatsApp. Marketplace es lo más frágil |
| P2 | QR externo por galería (4.3), panel del respaldo completo | — |

## 11. Pruebas go/no-go (hoy y mañana)

1. **Push de $0.01** de pey al celular de alguien del equipo: ¿llega a su banco? ¿Cuánto tarda? ¿Llega el webhook? ¿Cómo se ve el `concept`?
2. **QR de pey** escaneado y pagado desde un banco; webhook `codi.qr.payment_received`.
3. **Link de pago:** ¿qué métodos ofrece el checkout de `app.pey.mx` (CoDi QR, tarjeta)? Define cómo se hace la compra en 4.4 y la venta en 4.6.
4. **Google Code Scanner** en el teléfono de pruebas: decodificar el `qrString` y sacar el `IDC`.
5. **AURA** leyendo un WhatsApp de un número que no es contacto (para 4.5).

Si falla 1, todo el pago delegado se cae: hay que resolverlo antes de planear.

## 12. Decisiones abiertas

- Nombre del producto.
- Stack del backend (sugerencia: FastAPI) y dónde se despliega.
- FCM o polling para avisar al celular.
- ¿Quién del equipo tiene CoDi activo y en qué banco? (para las pruebas y la demo).
- ¿Cuenta pey del equipo con la CLABE de prueba o con una propia? (la propia tarda unos 5 días hábiles).
