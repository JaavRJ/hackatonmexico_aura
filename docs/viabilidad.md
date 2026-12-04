# Viabilidad: AURA + CoDi (pey) — Hackatón México 2026

> Análisis previo a `/uak-plan`. uak no decide la idea: convierte una idea elegida (IDEA.md) en tareas, las verifica y las integra. La viabilidad y la elección de la idea son decisiones del equipo.

## 1. Los tres hechos que definen el diseño

### pey solo COBRA
Endpoints (base `https://api.pey.mx`, auth `Bearer <api-key>`):

| Endpoint | Para qué | Datos clave |
|---|---|---|
| `POST /codi/qr` | QR CoDi | `amount`, `concept`, `expiration`, `numRef` → 201 |
| `POST /codi/pn` | Push CoDi al celular del pagador vía Banxico | `amount` (≤ 1,000,000), `phoneNumber` (10 dígitos), `concept`, `expiration` (≥ 360 s), `numRef`, `metadata` → `transactionId`, `codiId` |
| `POST /payment-link/create` | Checkout alojado (CoDi, tarjeta, Apple/Google Pay) | `amount`, `successUrl`, `backUrl` → `url` |

Webhooks (Standard Webhooks, firmados): `codi.qr.payment_received`, `codi.pn.payment_received`, `payment_link.status_updated` (PROCESSING/PARTIAL/PAID).

- **No hay endpoint para enviar dinero.** Quien paga siempre aprueba dentro de **su propia app bancaria**.
- **No hay evento de rechazo ni de expiración.** "No pagó" se infiere por tiempo (`expiration`). Para conciliar existen `GET /transaction/codi/qr/{id}` y `GET /transaction/{id}`, según el proyecto Abarpay, que los usa (falta confirmarlo en el spike). Ver también las lecciones técnicas en [ideas.md](ideas.md).
- No hay sandbox: se prueba en producción con $0.01. La CLABE de prueba de la doc se activa al instante, pero lo que se le paga no se devuelve. Una CLABE propia tarda unos 5 días hábiles.

### Las apps de banco y la accesibilidad
- AURA **ya lo contempla**: `SENSITIVE_PACKAGES` en `AuraAccessibilityService.kt` suspende a AURA en BBVA, Nu, Santander, Banamex, Banorte, Mercado Pago, SAT, IMSS, etc. Además, la app le dice al usuario "si tu banco lo pide, desactívala".
- BBVA documenta que bloquea el acceso si detecta "apps riesgosas", pero no menciona accesibilidad de forma explícita.
- Android (dic 2025) niega las vistas marcadas como sensibles (login, pagos) a los servicios que no declaran `isAccessibilityTool`. AURA **no lo declara** hoy (`res/xml/accessibility_service_config.xml`). Para una herramienta real para adultos mayores es legítimo declararlo, y eso refuerza el caso de "producto real".

**Conclusión:** AURA no debe operar apps de banco. Y con pey **no lo necesita**.

### Regla de diseño que se desprende
> **El adulto mayor recibe o pide dinero; nunca aprueba un pago a través de AURA.**
> Si el adulto mayor es el pagador, termina solo dentro de BBVA/Nu, donde AURA está suspendida, y el flujo falla para quien más lo necesita.
> Si es el cobrador, o si el pagador es un familiar, AURA nunca entra a un banco.

## 2. Conceptos evaluados

Criterios del hackatón: uso de CoDi/pey 30%, impacto 25%, ejecución 15%, UX 15%, originalidad 15%. Requisito eliminatorio: generar un Mensaje de Cobro real y reaccionar a su resultado.

| # | Concepto | Cómo usa pey | Toca app bancaria | Veredicto |
|---|---|---|---|---|
| A | **"AURA, cóbrale"**: el adulto mayor con un ingreso pequeño (tiendita, comida, costura, renta de cuarto) cobra por voz. "Cóbrale 150 a Don Juan" → push CoDi al celular de Juan, o QR gigante en pantalla → webhook → AURA dice "Don Juan ya te pagó 150". | `/codi/pn` + `/codi/qr` + webhooks | No | **Recomendado.** Cumple el 30%, tiene alto impacto (inclusión financiera sin terminal ni comisión) y la demo es clara. |
| B | **"AURA, pídele a mi hijo"**: red de apoyo. El adulto mayor pide por voz dinero o un gasto (gas, despensa) a un familiar → push CoDi al familiar → webhook → AURA avisa "Tu hija ya te mandó los 300". | `/codi/pn` + webhooks | No (el que paga es el familiar, en su app) | Viable. Puede ir dentro de A como un segundo "cobro". |
| C | **"Guardián de cobros"**: AURA lee en voz alta las notificaciones de cobro CoDi que le llegan al adulto mayor y alerta sobre posibles fraudes. | Ninguno (no genera cobros) | Lee notificaciones | **No cumple** el requisito. A lo mucho, función secundaria. |

**Propuesta:** A como núcleo, B como segundo caso dentro del mismo flujo, y C opcional si sobra tiempo.

## 3. Trabajo nuevo que implica (para el plan)

1. **Backend pequeño** (público, HTTPS): guarda la API key (nunca va en el APK), crea los cobros, recibe y verifica la firma de los webhooks, y avisa al teléfono (FCM o polling).
2. **Intent de voz "cobrar"** en el motor de AURA: monto, contacto → teléfono, y confirmación hablada antes de enviar.
3. **Pantalla de cobro** en modo Simple: QR grande y estado ("esperando… / ya pagó / no pagó a tiempo").
4. **Timeout** por `expiration`, porque no hay evento de rechazo.
5. **Historial** simple ("¿quién me ha pagado hoy?").
6. **Entregables:** APK público, video de máx. 3 min con un cobro completo y declaración de AURA como componente previo (el repo existe desde sep 2026).

## 4. Realismo (qué decir al jurado)

- El dinero llega a la CLABE ligada a la cuenta de pey. En producto real, cada usuario necesita su propio `bankAccountId` (alta de CLABE, unos 5 días hábiles). En la demo se usa la del equipo.
- El pagador necesita CoDi activado en su banco. Está documentado que la activación cuesta trabajo en algunos bancos. Falta verificar qué bancos del equipo reciben el push.

## 5. Gate go/no-go (hoy, antes de planear)

1. Una persona del equipo crea la API key en portal.pey.mx y la guarda en `.env`. Nunca se pega en el chat.
2. Configurar el webhook (por ejemplo con un túnel temporal).
3. Hacer `POST /codi/pn` por $0.01 al celular de un compañero con CoDi activo.
4. Confirmar que **(a)** la solicitud aparece en su app bancaria y **(b)** el webhook `codi.pn.payment_received` llega.

Si falla (a), se prueba el QR (`/codi/qr`), que no depende del registro del celular. Si fallan los dos, se replantea la idea antes de planear.

## Fuentes
- https://docs.pey.mx (create-qr, create-push-notification, create-payment-link, webhooks, openapi.json)
- https://hackatonmexico.com/reglas
- https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html
- https://www.bbva.mx/personas/centro-de-ayuda/antifraude.html
- https://www.banxico.org.mx/sistemas-de-pago/codi-cobro-digital-banco-me.html
- https://www.xataka.com.mx/aplicaciones/codi-guia-definitiva-como-pagar-como-vender-que-no-solo-codigos-qr-que-bancos-participan-mexico
