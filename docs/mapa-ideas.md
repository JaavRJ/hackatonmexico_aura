# Mapa de ideas: dónde se cruzan AURA, CoDi y pey

Contexto: [cliente.md](cliente.md) (cliente, ley, por qué CoDi no despegó) y [viabilidad.md](viabilidad.md) (API de pey).

## 0. El bloqueo de los bancos

**Qué pasa:** con el servicio de accesibilidad de AURA **activo**, la app del banco no abre, aunque AURA esté "suspendida" por su lista `SENSITIVE_PACKAGES`. El banco revisa qué servicios están **encendidos** en el sistema, no lo que hacen. Es un patrón documentado: un banco detecta un servicio de accesibilidad activo y se niega a operar hasta que se apague ([caso Norton/Bangkok Bank](https://community.norton.com/t/app-lock-prevents-bangkok-bank-app-from-working/229119)).

**Qué NO vamos a hacer:** esquivar los controles del banco (ocultar el servicio, engañar a la detección, etc.). Viola los términos del banco, expone la cuenta del usuario y, frente al jurado, sería un riesgo de seguridad.

**Salidas legítimas, en orden:**
1. **Declarar `android:isAccessibilityTool="true"`.** AURA es una herramienta de accesibilidad real para adultos mayores; es justo la categoría que Google exime ([política de Play](https://support.google.com/googleplay/android-developer/answer/10964491), [Android Developers, dic 2025](https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html)). Algunos bancos distinguen entre servicios y solo bloquean ciertos. **Prueba:** agregarlo, reinstalar y abrir el mismo banco.
2. **"Pausa para tu banco".** Antes de abrir el banco, AURA se apaga sola (`AccessibilityService.disableSelf()`) y dice: *"Me apago para que tu banco abra. Cuando termines, mantén los dos botones de volumen y regreso."* Para encenderla de nuevo se usa el atajo de accesibilidad de Android, que la persona activa una sola vez. **Prueba:** si el atajo la reactiva con un gesto en el teléfono del equipo.
3. **Diseñar para que el adulto mayor no necesite abrir su banco.** Es la salida más robusta: que el que apruebe en su banco sea otra persona (familiar, comprador) o que AURA solo intervenga antes o después. Varias ideas de abajo van por aquí.
4. **A futuro:** pedirles a los bancos que pongan a AURA en su lista de herramientas permitidas. La homologación de Banxico (14 dic 2026) es un buen argumento para tener esa conversación.

## 1. Qué aporta cada pieza

| AURA (ya existe) | CoDi | pey |
|---|---|---|
| Ve y opera cualquier app (menos bancos) | Pago instantáneo entre cuentas, sin comisión | Crea cobros: push a un celular, QR, link de pago |
| Lee notificaciones y chats; sugiere respuestas | **El push llega al banco del dueño real de ese celular** (identidad validada por el banco) | Webhooks firmados cuando se paga |
| Voz, modo Simple, gestos faciales, Gemma local | Monto y concepto fijos; el pagador no puede editarlos | `metadata`, `numRef` para conciliar |
| Tarjeta de familiar | Aprobación con la biometría del banco | Solo cobra; no envía dinero |

**El hallazgo clave:** un cobro CoDi por push **solo lo puede aprobar quien controla la cuenta bancaria ligada a ese celular**. Eso convierte a CoDi en algo más que un pago: es una **prueba de identidad** respaldada por un banco. Ningún proyecto de referencia lo usa así.

## 2. Ideas por área

Escala de 1 a 5. **Sin banco** = el adulto mayor no necesita abrir su app bancaria.

| # | Área | Idea | Uso de pey | Impacto | Originalidad | Sin banco | Viable en 8 días |
|---|---|---|---|---|---|---|---|
| 1 | Protección | **"¿De verdad eres tú?"**: verificación de identidad con un cobro de un centavo | 4 | 5 | 5 | ✅ | 4 |
| 2 | Familia | **La cooperacha de la casa**: la familia cubre los gastos del adulto mayor | 5 | 4 | 2 (Coperacha ya ganó 3.º) | ✅ | 4 |
| 3 | Cuidado | **Visitas de confianza**: cuidadora, enfermera o técnico a domicilio. AURA confirma la visita y la familia paga | 4 | 4 | 4 | ✅ | 3 |
| 4 | Barrio | **Mandaditos por voz**: "tráiganme las tortillas y el gas" → vecino de confianza → cobro al adulto mayor o a la familia | 4 | 4 | 3 (se parece a Barrio) | ✅ si paga la familia | 3 |
| 5 | Ingreso | **El adulto mayor cobra** (venta, renta, servicios) por voz con QR gigante | 5 | 3 | 2 (Varísimo) | ✅ | 5 |
| 6 | Ayuda humana | **Nieto por un rato**: cuando AURA no puede, conecta con un voluntario o estudiante; la familia paga la sesión por CoDi | 3 | 3 | 4 | ✅ | 2 |
| 7 | Agentes | **AURA hace mandados que cuestan** (recargas, servicios) con aprobación del familiar, estilo MPP-CoDi | 3 | 3 | 4 | ✅ | 2 (necesita proveedor real) |
| 8 | Discapacidad | **Cobrar con gestos** (Neuro-Switch) para vendedores con discapacidad motriz | 4 | 3 | 5 | ✅ | 2 (Neuro-Switch no está hecho) |
| 9 | Aprendizaje | **Escuela de pagos con centavos**: misiones reales de $0.01 guiadas | 4 | 4 | 3 | ❌ (necesita banco) | depende del bloqueo |

### La más fuerte: 1. "¿De verdad eres tú?"

El fraude más común contra adultos mayores es la llamada o el mensaje de "soy tu nieto, estoy en problemas, deposítame", o el falso funcionario del banco o de la pensión ([Condusef vía El Imparcial](https://www.elimparcial.com/dinero/2026/08/27/fraude-bancario-en-mexico-aumenta-18-y-las-llamadas-siguen-siendo-una-de-las-principales-vias-de-engano-alerta-la-condusef/)).

1. Llega un WhatsApp de un número nuevo: *"Abue, soy Juan, cambié de número, necesito que me deposites 5,000"*. AURA lo lee (ya lee notificaciones) y detecta la petición de dinero.
2. AURA: *"Alguien dice ser Juan y te pide dinero. Antes de nada, voy a comprobar que sea él."*
3. El backend manda un **cobro CoDi de $0.01 por push al número de Juan que ya está guardado** en la familia (no al número nuevo).
4. Solo el Juan de verdad lo ve y lo aprueba en **su** banco → webhook → AURA: *"Sí era Juan."*
5. Si no aprueba en X minutos: *"Juan no confirmó. No deposites nada. Ya le avisé a tu hija."*

**Por qué es fuerte:** el adulto mayor no abre su banco (el bloqueo deja de importar). Usa pey de verdad (push + webhook + timeout). Ataca el problema número uno del segmento. Y es algo que solo AURA puede hacer, porque lee los mensajes en cualquier app.

**Límites a validar:** el familiar debe tener CoDi activo. Hay que conservar el centavo o devolverlo. Detectar "petición de dinero" en un chat requiere un buen prompt y cuidado con los falsos positivos. Y el estafador podría escribir desde el número real si se lo robó (caso raro, fuera de alcance).

### Un hilo que une varias ideas: **"Círculo de confianza"**
1 + 2 + 3 comparten la misma base: el adulto mayor tiene un círculo (familia, cuidadora, tienda de confianza) y **CoDi es la capa que confirma quién es quién y quién pagó**. Un mismo producto podría tener:
- **Verificar** a quien pide dinero (idea 1).
- **Pedirle** a la familia que pague o coopere (idea 2).
- **Confirmar** visitas y servicios a domicilio, pagados por la familia (idea 3).

Para el hackatón: 1 como núcleo y, si da tiempo, 2 o 3 como segundo caso.

## 2b. Segunda ronda: abrir más el ángulo

Tres giros para salir del "adulto mayor que paga":
- **Cambiar quién es el usuario**: también personas con discapacidad, baja alfabetización, hablantes de lenguas indígenas y vendedores de tianguis. Son "modo multilenguaje" y "modo cuidador", que ya están en el roadmap de AURA.
- **Cambiar quién paga**: la familia, un negocio, una institución.
- **Cambiar el papel de AURA**: además de ayudar a pagar, AURA **opera otras apps** para que el dinero se mueva por CoDi.

| # | Idea | Cómo se mueve el dinero (pey) | Qué hace AURA que nadie más puede | Impacto | Originalidad | Sin banco | 8 días |
|---|---|---|---|---|---|---|---|
| 10 | **Corresponsal de barrio** (efectivo → CoDi): quien solo tiene efectivo necesita pagar algo que solo acepta digital (trámite, servicio). Va con la tiendita de confianza, le da el efectivo y la tiendita paga el cobro CoDi por él | Cobro push a la tienda; webhook = comprobante para el adulto mayor | Arma el cobro por voz, lee en voz alta quién pagó y guarda el comprobante grande | 5 (es el puente que la ley necesita) | 5 | ✅ | 3 |
| 11 | **AURA publica y cobra**: "vende la bicicleta del garage" → AURA toma la foto, publica en Facebook Marketplace (opera la app) y, cuando un comprador acepta, manda un link de pago pey | Link de pago + webhook `payment_link.status_updated` | Opera Marketplace sin que la persona aprenda la app | 3 | 4 | ✅ | 3 |
| 12 | **Estancias de día y casas de retiro (B2B)**: la estancia cobra mensualidades a las familias por push; AURA, en el teléfono del residente, avisa "tu hijo ya pagó tu mes" y hace el modo cuidador | Push mensual + webhook + recordatorios | Puente afectivo entre residente y familia | 4 | 3 | ✅ | 4 |
| 13 | **Tanda del club de la tercera edad**: AURA organiza la tanda por voz, cobra a cada integrante en su turno y anuncia quién ya pagó | Pushes por ronda + webhooks | Lo coordina todo por voz, en grupos de WhatsApp | 3 | 3 (Varísimo la tenía en "lo que sigue") | ✅ si paga quien sí puede | 4 |
| 14 | **Cobrar en tu lengua**: vendedora de tianguis que habla náhuatl, maya o mixteco dicta el cobro en su lengua y AURA genera el QR o el push | QR/push + webhook | Voz multilenguaje (en el roadmap); validar qué tan bien lo hace el modelo | 5 | 5 | ✅ | 2 (riesgo del modelo) |
| 15 | **Gasto de la pensión en voz alta**: AURA lee las notificaciones del banco (no abre la app) y dice "te quedan 1,200 de tu pensión; este mes pagaste 3 veces la luz" | Débil: pey casi no participa | Lee notificaciones de cualquier app | 4 | 3 | ✅ | 4 (pero falla el 30%) |
| 16 | **Cobro con gestos para vendedores con discapacidad motriz** (Neuro-Switch) | QR/push + webhook | Gestos faciales | 4 | 5 | ✅ | 2 |
| 17 | **Rutinas que se pagan solas**: un familiar le enseña a AURA una tarea ("pedir cita del IMSS") y AURA la repite; la familia paga con CoDi los servicios del cuidador remoto | Push + webhook | Rutinas aprendidas | 3 | 4 | ✅ | 1 (rutinas sin terminar) |

### Las tres que más destacan de esta ronda
- **10, Corresponsal de barrio:** es la más alineada con la ley. Quien vive de efectivo no se queda fuera: la tiendita de confianza convierte su efectivo en un pago CoDi, y AURA es la que entiende, arma y confirma. El adulto mayor nunca abre un banco y la tiendita gana clientes. Hay que revisar el marco: actuar como "corresponsal" informal podría rozar la regulación financiera, así que hay que plantearlo como "la tienda paga por ti, tú le das el efectivo", que es un favor entre particulares.
- **12, Estancias de día (B2B):** tiene un cliente que paga muy claro (la estancia) y un uso de pey recurrente y real. Es menos "wow", pero es el modelo de negocio más sólido.
- **14, Cobrar en tu lengua:** es el máximo de impacto y originalidad, pero depende de que el modelo de voz entienda lenguas indígenas. Habría que probarlo hoy antes de considerarla.

### Combinaciones posibles
- **1 + 10** ("¿De verdad eres tú?" + Corresponsal): AURA como **guardián del dinero de quien no es digital**. Verifica a quien le pide dinero y le ayuda a pagar con efectivo a través de alguien de confianza.
- **12 + 1**: estancias que cobran a las familias + verificación contra fraudes para los residentes.

## 3. Pruebas pendientes en teléfono
1. Con `isAccessibilityTool="true"`, ¿el banco sigue bloqueando? ¿El atajo de volumen reactiva a AURA después de `disableSelf()`?
2. ¿AURA lee los WhatsApp entrantes de números que no son contactos?
3. Cobro de $0.01 con pey: push + webhook, y cuánto tarda en llegar.
