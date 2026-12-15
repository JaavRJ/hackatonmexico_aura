# IDEA · AURA Respaldo (nombre por fijar)

> Reto: Hackatón México 2026 (tema libre con API de pey/CoDi) · Evento: 14 nov – 15 dic 2026, postulación y entrega 15 dic 23:59 (America/Mexico_City).
> Especificación completa: [docs/concepto-respaldo.md](docs/concepto-respaldo.md). Contexto: [docs/cliente.md](docs/cliente.md), [docs/mapa-ideas.md](docs/mapa-ideas.md), [docs/viabilidad.md](docs/viabilidad.md).
> Etiquetas: **[Decidido]** · **[Recomendado]** · **[Por validar]**.

## 0. Nombre y marca
- Nombre: **por fijar** (opciones en discusión) · repo: `JaavRJ/hackatonmexico_aura` · tagline: **"Un toque. AURA hace el resto."** [Recomendado]
- Cambiar el nombre después de T−50% requiere una `uak decision` humana.

## 1. Una línea
Para **adultos mayores, adolescentes y personas con poca soltura tecnológica**, que se están quedando fuera de la transición al pago digital (solo 15–21% de las personas de 60+ paga en digital; ENIF), **AURA Respaldo** les permite **pagar y cobrar con un toque, con alguien de confianza que respalda el pago y AURA haciendo todo lo demás**, a diferencia de **aprender la app del banco o depender del efectivo**.

Ventaja frente a otros equipos: los proyectos ganadores anteriores (Varísimo, Abarpay, Barrio, pey-hackathon) ayudan **a quien cobra** y dan por hecho un pagador que ya sabe usar CoDi. Nosotros resolvemos **al pagador**: quien pide nunca abre un banco, así que el bloqueo de accesibilidad de las apps bancarias no aplica.

## 2. Usuarios
| Persona | Momento | Necesidad | Paso |
|---|---|---|---|
| Don Roberto, 72 | Compra, vende o recibe un "abue, deposítame" | Pagar o cobrar sin aprender apps y sin caer en fraudes | 1, 3, 4, 5 |
| Sofi, 13 | En la cooperativa sin dinero | Pagar con permiso de mamá | 2 |
| Laura, 40 (respaldo) | Le llega un cobro de su papá o su hija | Aprobar con un toque, con límites claros | 1, 2, 3 |
| Don Pepe (comercio) | Cobra en su tiendita | Saber al instante que ya le pagaron | 2 |

## 3. Caso de demo
Una familia (Roberto, Laura, Sofi) y la tiendita de Don Pepe, que es del propio equipo y cobra con su propia cuenta pey. Todos los cobros son **reales de $0.01–$1** con CoDi. Recorre las cinco piezas: Protección, Corresponsal, Rutinas, Agentes, Publica y cobra.

## 4. Flujo de la demo (≤ 6 pasos, ≤ 3 min; cada paso = una tarea vertical)
| # | El usuario hace | Ve en pantalla | API | Prio |
|---|---|---|---|---|
| 1 | Roberto: "mi respaldo es Laura" | "Verificando a Laura…" → **"Laura verificada"** (cobro de $0.01 aprobado) | `POST /api/circle/invite` → pey `POST /codi/pn` + webhook | P0 |
| 2 | Sofi toca **Pagar** y escanea el QR de la caja | Caja: "Esperando al respaldo de Sofi"; Laura aprueba → **"¡Mamá ya pagó!"** en los dos celulares | `POST /api/pay/scan` → regla → pey `/codi/pn` + webhook | P0 |
| 3 | Roberto: "pide mis tortillas a Don Pepe" | Un asistente (MCP) busca en la tienda de Don Pepe y crea el pedido; Roberto dice "sí" → Laura paga → "Tu pedido está pagado" | MCP `crear_pedido` → `POST /api/pay/scan` | P1 |
| 4 | Roberto: "vende la bici en 1,500" / "cóbrale 150 a Juan" | Link o push enviado → **"Ya te pagaron"** | pey `/payment-link/create` o `/codi/pn` + webhook | P1 |
| 5 | Llega "Abue, soy Juan, deposítame" | "Voy a comprobar que sea Juan…" → **"No deposites nada"** | `POST /api/verify` → pey `/codi/pn` $0.01 + timeout | P1 |
| 6 | Laura fija "Sofi: hasta $100/día" | La siguiente compra de Sofi va directo, sin preguntar | `PUT /api/rules` | P0 (simple) |

- **El momento wow en una frase:** Sofi escanea, la caja dice "esperando a mamá" y en segundos los dos celulares gritan "¡Pagado!", sin que nadie abra un banco. Segundos hasta el wow: ~45.
- **Plan B:** video grabado de la historia completa (martes 8 dic). Los pasos que dependen de la red o del banco tienen la grabación precargada.

## 5. Núcleo técnico
- **Método:** máquina de estados de pagos en el servidor. Solo un webhook firmado de pey (Standard Webhooks) o `GET /transaction/{id}` mueven un pago a `PAGADO`. Timeout propio por `expiration`, porque pey no avisa rechazos. Conciliación por ids y `metadata`, nunca por `concept`.
- **El LLM no produce montos ni estados de pago.** El LLM (Gemma local o nube, ya en AURA) solo entiende la intención ("pide mis tortillas", "cóbrale a Juan"), detecta peticiones de dinero en chats y navega tiendas. Montos, reglas y estados los decide el backend.
- **Validación honesta:** cobros reales en vivo (centavos) con su `transactionId` visible en el panel y en el video.

## 6. Datos (contrato en `server/app/schemas/`) [Recomendado]
| Entidad | Campos clave | Fuente |
|---|---|---|
| Persona | id, nombre, celular, rol, token de dispositivo | Alta en AURA |
| Vínculo | usuario → respaldo, estado, transactionId de verificación | Alta + webhook |
| Regla | vínculo, límite diario, máx. por pago, comercios, horario | Panel del respaldo |
| Comercio | id, nombre, credencial pey propia (cifrada), secreto de webhook | Alta del comercio |
| Cobro | IDC / paymentLinkId, monto, comercio, saleId, estado | pey |
| Pago | quién pide, quién paga, cobro, codiId, transactionId, estado | Backend + pey |
| EventoWebhook | webhook-id, tipo, payload | pey |

## 7. IA y APIs externas (cada una = spike de 30 min + plan B grabado)
| Uso | Modelo/API [Por validar] | Dueño de la clave | Plan B |
|---|---|---|---|
| Cobros CoDi (QR, push, link) y webhooks | pey `api.pey.mx` | Titular de la cuenta pey del equipo (`.env`, nunca en el chat ni en el APK) | Video del cobro real |
| Entender intención y navegar apps | Gemma 4 E2B local / nube (ya en AURA) | Equipo (`local.properties` / `.env`) | Comandos fijos de demo |
| Leer el QR | Google Code Scanner (ML Kit) | — | Pegar el `qrString` |
| Avisos al celular | FCM [Por validar] o polling corto | Equipo | Polling |

## 8. Rúbrica → evidencia
| Criterio oficial | Peso | Paso/artefacto que lo prueba |
|---|---|---|
| Uso de CoDi y de la API de pey | 30% | Pasos 1, 2, 4 y 5: push, QR y link reales + webhooks + conciliación en el panel |
| Impacto y relevancia | 25% | Ley de pagos digitales (vigente 5 nov) + homologación de Banxico (14 dic) + datos de ENIF y Condusef en el pitch |
| Ejecución técnica | 15% | Máquina de estados, webhooks verificados, agente de accesibilidad operando apps |
| Experiencia y diseño | 15% | Modo Simple, voz, un toque, 7:1 de contraste, heurísticas de Nielsen documentadas |
| Originalidad | 15% | Pago del lado del pagador; CoDi como prueba de identidad (verificación con $0.01) |

## 9. Alcance
- **Fuera:** AURA operando apps bancarias (nunca); dinero de terceros concentrado en nuestra cuenta (prohibido, sección 7); recargas con tarjeta.
- **Comercio ficticio y dinero real:** la tiendita de Don Pepe es del equipo; los cobros son reales.
- **Idioma de la interfaz:** español de México.
- **Ética y datos:** datos mínimos (nombre, celular, montos), nada de saldos ni de datos bancarios; consulta a legal@pey.mx antes del 15 dic (sección 7.7).

## 10. Datos citables (verificados el 4 dic 2026)
| Dato | Fuente |
|---|---|
| Ley de Economía Digital vigente desde el 5 nov 2026; no prohíbe el efectivo | https://www.infobae.com/mexico/2026/11/10/ley-de-pagos-digitales-gobierno-de-mexico-permitira-el-uso-de-efectivo-en-los-siguientes-casos/ |
| Homologación de las apps bancarias para CoDi/DiMo, límite el 14 dic 2026 | https://sidof.segob.gob.mx/notas/5790863 |
| CoDi: 23.2 M de cuentas validadas contra una meta de 37 M | https://expansion.mx/economia/2026/09/29/mexico-quiere-emular-a-brasil-y-masificar-en-un-ano-los-pagos-digitales |
| Solo 21% (hombres) y 15% (mujeres) de las personas de 60+ hacen pagos digitales | https://www.gob.mx/cms/uploads/attachment/file/813493/Boletin_IF_16_2023.pdf |
| Adultos mayores, ~3 de cada 10 quejas por fraude bancario | https://www.elimparcial.com/dinero/2026/04/13/adultos-mayores-concentran-3-de-cada-10-denuncias-bancarias-por-fraude-condusef-alerta-que-los-principales-agresores-suelen-estar-en-casa/ |
