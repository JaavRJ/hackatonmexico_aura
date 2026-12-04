# Ideas: AURA + CoDi (pey)

> **Descartada (4 dic 2026):** "AURA Vende" es Varísimo sin WhatsApp Business y ayuda a quien cobra, no a nuestro cliente. La propuesta vigente está en [cliente.md](cliente.md). El análisis de los proyectos de referencia y las lecciones de pey (secciones 1 y 4) siguen siendo válidos.

Contexto: [viabilidad.md](viabilidad.md). Regla: el adulto mayor **recibe o pide** dinero y nunca aprueba un pago a través de AURA.

## 1. Lo que hicieron los proyectos de referencia

| Proyecto | Qué es | Qué le funcionó | Qué copiamos |
|---|---|---|---|
| **Varísimo** | Bot de WhatsApp: "cobra 10 al 55…" por texto, voz o foto del ticket → push CoDi → "Entró un pago" en el mismo chat | Cero apps nuevas. Confirmación con código antes de cobrar. Cobro real de $0.01 en la demo | El cobro vive dentro de la conversación y se confirma antes de enviarlo |
| **Abarpay** (tienditapp) | Caja de tiendita para Android: escáner, voz, fiado, inventario, QR CoDi | La verdad la da el servidor: `pending → paid_pey` solo con webhook firmado o conciliación. Estados `por_conciliar`. Polling cada 3 s como respaldo | Máquina de estados de cobro + `GET /transaction/codi/qr/{id}` para conciliar |
| **Barrio** | Marketplace de barrio: pedido → el negocio acepta → cobro CoDi → código de recogida | Ciclo completo con timeout (8 min sin respuesta = se cancela sin cobro). Sellos por alcaldía | Timeouts explícitos y un detalle "de cariño" que da ganas de volver |
| **pey-hackathon** (CLI, Portero, Cobranza, MPP) | Herramientas para desarrolladores y antifraude sobre pey | Encontraron fallas reales de la API y construyeron confianza (límites, lista "no me cobren", mandatos con passkey) | Hallazgos técnicos (abajo) y que la **confianza** es un tema que el jurado premia |

**El patrón ganador:** un cobro real y en vivo durante la demo + una interfaz que la gente ya usa (chat o voz) + el servidor como única fuente de verdad + un ángulo humano claro.

**Por qué "AURA, cóbrale" se queda corto:** es Varísimo con voz. No usa lo único que ningún otro proyecto tiene: **un agente que ve y opera cualquier app del teléfono**.

## 2. Lo que solo AURA puede hacer (ya existe en el código)

- Leer y operar la pantalla de **cualquier** app (AccessibilityService), sin que la app coopere.
- Leer notificaciones entrantes (`NotificationListenerService`) y sugerir respuestas en chats (`ReplyCoordinator`).
- Mandar WhatsApp por voz ("dile a mi hijo que…").
- Modo Simple: tarjetas grandes y lectura en voz alta. Modo Neuro-Switch: micro-gestos faciales.
- Gemma local en el teléfono, con respaldo en la nube.
- Se suspende sola en apps de banco.

## 3. Propuesta: **AURA Vende** — "tu negocio, sin aprender nada nuevo"

> Doña Lupe vende tamales y gelatinas por WhatsApp. No sabe usar apps de cobro y le da miedo la transferencia. Con AURA no aprende nada: sigue usando su WhatsApp de siempre. **AURA vende por ella.**

### Flujo de la demo (3 min)
1. **Llega un pedido** a WhatsApp: "Doña Lupe, me aparta 6 tamales y 2 gelatinas?". AURA lo lee de la notificación y lo dice en voz alta: "Laura quiere 6 tamales y 2 gelatinas. Son 150 pesos. ¿Le cobro?".
2. **Doña Lupe dice "sí"** (o asiente con un gesto, en modo Neuro-Switch).
3. AURA **crea el cobro CoDi** (push al celular de Laura, vía backend → pey) y **escribe sola en el chat de WhatsApp**: "¡Claro! Te llegó un cobro CoDi de $150 a tu banco 🫔".
4. Laura paga desde su banco → **webhook firmado** → backend → AURA.
5. AURA **avisa con voz y pantalla grande** ("¡Laura ya te pagó 150!") y **responde en el chat**: "¡Pago recibido, gracias! Pasa a las 6". Lleva la cuenta del día.
6. Si Laura no paga dentro del tiempo: "Laura no ha pagado. ¿Le recuerdo?". AURA reenvía el cobro.

**Wow:** en vivo, el teléfono se maneja solo dentro de WhatsApp, entra un pago real y AURA contesta sin que nadie toque nada. Ningún otro proyecto lo hace sobre el WhatsApp personal, sin la API de WhatsApp Business.

### Módulos extra (si da el tiempo, en este orden)
1. **Cobro presencial con QR gigante:** "AURA, cóbrame 45" → QR de pantalla completa en modo Simple → voz al confirmar.
2. **Libreta por voz:** "¿Cuánto vendí hoy?", "¿Quién me debe?". Fiado con recordatorio por WhatsApp + cobro CoDi.
3. **Tanda de la familia:** AURA organiza la tanda, manda un cobro CoDi a cada integrante en su turno y avisa quién falta.
4. **Escudo:** si le llega a Doña Lupe un cobro CoDi que no esperaba, AURA lo explica y la alerta antes de que abra su banco (no usa pey; es valor añadido).

### Por qué gana en cada criterio
| Criterio | Peso | Argumento |
|---|---|---|
| Uso de CoDi/pey | 30% | Push + QR + webhooks firmados + conciliación + reintento. Cobro real en vivo |
| Impacto | 25% | Adultos mayores y negocios informales: inclusión financiera sin terminal, sin comisión y sin aprender apps |
| Ejecución técnica | 15% | Agente de pantalla + backend con máquina de estados verificada |
| UX/Diseño | 15% | Voz, tarjetas grandes, gestos faciales, accesibilidad nativa |
| Originalidad | 15% | Primer proyecto que **opera las apps que ya usas** para cobrar, en vez de pedir que uses una nueva |

## 4. Lecciones técnicas de pey (reportadas por otros equipos; validar en el spike)
- Siempre mandar `numRef`: sin él, el banco responde "Operación denegada" aunque la doc lo marque opcional.
- Nunca conciliar por `concept`, porque pey lo sanea. Conciliar por `transactionId`/`numRef`/`metadata`.
- No hay webhook de rechazo ni expiración: usar timeout por `expiration` + `GET /transaction/codi/qr/{id}` o `GET /transaction/{id}`.
- El webhook puede traer campos en la raíz, no dentro de `data` (Abarpay recibió un 400 por eso).
- Deduplicar webhooks por id de evento y transacción. La venta solo pasa a "pagada" por webhook firmado o conciliación, nunca por lo que diga la pantalla.

## 5. Riesgos
- **Escribir en WhatsApp por accesibilidad:** AURA ya lo hace con confirmación; en "turbo" lo hace sin revisión final. La demo debe usar una respuesta prefijada y confirmada.
- **Detectar el pedido y el monto:** usar un catálogo corto de la vendedora (precios) + LLM. Si hay duda, AURA pregunta.
- **Teléfono del cliente:** se toma del contacto de WhatsApp. Si no hay número, se usa QR o link de pago.
