# Nuestro cliente: quien tiene que pagar digital y no puede

Base: [viabilidad.md](viabilidad.md). Idea descartada: "AURA Vende" en [ideas.md](ideas.md), por ser Varísimo sin WhatsApp Business.

## 1. El contexto (con el peso real de cada fuente)

| Hecho | Qué tan firme es |
|---|---|
| La **Ley de Economía Digital para Pagos Digitales y Electrónicos** está vigente desde el 5 nov 2026. **No prohíbe el efectivo.** Permite que la SHCP fije sectores donde se pague solo en digital. Para los negocios aceptar pagos digitales es opcional; para el gobierno es obligatorio en trámites. | Varias fuentes coinciden; falta el texto del DOF y los lineamientos de la SHCP |
| **Banxico homologa la experiencia de transferencias** (SPEI, DiMo, CoDi) en todas las apps bancarias: flujo de máximo 4 etapas. En un push CoDi ya no se pueden editar los datos del beneficiario. Fecha límite: **14 dic 2026**. | Circular publicada en el DOF (17 jun 2026). No leímos la guía técnica |
| Apoyos y pensiones "tendrán salida directa a pagos digitales" (dicho de la ABM). La app del Banco del Bienestar se alinea a Banxico. | Nota de prensa, no un hecho oficial |
| Solo **21% de los hombres y 15% de las mujeres de 60+** hacen pagos digitales. Cerca de 1 de cada 10 usa banca móvil. 47% depende de sucursal o cajero. | ENIF 2021 (CNBV); dato viejo pero oficial |
| Los adultos mayores han llegado a ser **~3 de cada 10 quejas por fraude** bancario. En 2026 el fraude creció 18-19%, sobre todo por llamadas. | Condusef vía prensa; el periodo del 32% no es claro |

**Lectura:** la transición ya empezó. Nadie obliga hoy al adulto mayor a dejar el efectivo, pero cada vez más trámites, apoyos y comercios lo van a empujar a lo digital, y es el grupo que menos lo usa y el más atacado por fraude.

## 2. Por qué CoDi no despegó

- **Era voluntario para los bancos**, así que muchos no lo promovieron.
- **Sin incentivos** para usuarios ni comercios. La meta de 37 M de cuentas validadas llegó a 23.2 M (jul 2026).
- **Fricción:** activarlo es difícil en varios bancos (Xataka lo intentó en Banamex, BBVA, Azteca y HSBC) y cada app tiene su propio flujo. Banxico lo está corrigiendo con la homologación.
- **Desconocimiento:** el propio estudio de Banxico dice que una parte de la gente no sabe que CoDi existe.
- **La pandemia** aceleró SPEI y las tarjetas, no CoDi.
- **Lo que nadie dice:** un cobro CoDi que llega al celular ("Se le solicita un pago") **se ve igual que un fraude**. Para quien ya teme a las estafas, aceptar un cobro que no pidió es justo lo que le han dicho que nunca haga.

## 3. En qué fallan las ideas de referencia para nuestro cliente

Las cuatro ayudan **a quien cobra** y dan por hecho un pagador que ya tiene CoDi activo, confía en él y sabe usarlo. Ese pagador es justo el que no existe en el segmento donde CoDi falló.

| Proyecto | Supone que el pagador… | Por qué falla con un adulto mayor |
|---|---|---|
| Varísimo | Recibe un push y lo paga | No sabe si es real. No sabe dónde aceptar. Si se traba, el comerciante no puede ayudarle |
| Abarpay | Escanea el QR en la tiendita | Escanear un QR desde la app del banco es la parte difícil |
| Barrio | Instala una app nueva y pide desde ahí | Otra app más que aprender |
| pey-hackathon (Portero) | — | Es antifraude **para comercios y desarrolladores**, no le habla a la persona que paga |

## 4. Nueva regla de diseño

> **AURA nunca toca la app del banco. La persona da el toque final. AURA explica antes, protege durante y confirma después.**

Y como pey solo cobra, **el 30% de pey viene del lado que cobra**: construimos una **caja mínima** (web) más un backend que crea el cobro y recibe el webhook. AURA no "paga con pey"; AURA acompaña a quien paga un cobro hecho con pey.

## 5. Propuesta: **AURA Paga Conmigo**

### Núcleo (no depende de leer la app del banco)

**A. Cobro verificado.** La tienda de Don Pepe cobra desde la caja AURA (push CoDi al celular de Don Roberto, con `numRef` y `metadata`). Al llegar la notificación del banco, AURA la compara con el backend (teléfono, monto, `codiId`, ventana de tiempo):
- Coincide: *"Este cobro sí es de la Tienda de Don Pepe, 85 pesos, lo que acabas de comprar. Abre tu banco y acéptalo."* Tarjeta grande en modo Simple, con el nombre y el monto.
- No coincide: *"No reconozco este cobro. No lo aceptes. ¿Le aviso a tu hija?"*

Límite honesto: la verificación solo cubre comercios que usan la caja AURA. Para cualquier otro cobro, AURA dice "no lo reconozco", que ya es útil pero no es un antifraude universal.

**B. Pago acompañado.** Don Roberto se traba o no tiene CoDi activo. Dice *"que lo pague mi hija"* (o usa la tarjeta roja de familiar, que ya existe). El backend manda **otro push CoDi del mismo cobro al celular de la hija** → ella paga en su banco → webhook → la caja marca pagado y AURA le dice a Don Roberto: *"Tu hija ya pagó. Ya te puedes llevar tus cosas."*

Es el puente para quien aún no puede pagar digital: no se queda sin comprar ni depende de llevar efectivo.

### De apoyo (si da el tiempo)

**C. Práctica de un centavo.** Primer uso: AURA invita a Don Roberto a "pagar un centavo de práctica" (QR o push real de $0.01 con pey), lo guía y, al llegar el webhook, celebra: *"¡Lo lograste! Así se paga con CoDi."* Ataca directo el desconocimiento y el miedo, con dinero real y riesgo cero.

### Siguiente (fuera del hackatón o según las pruebas)
- Guía dentro del banco ("toca el botón verde de abajo") en modo solo lectura, **si** la prueba 1 lo permite. Es lo que la homologación de Banxico vuelve viable en todos los bancos.
- Comprobante grande en voz y aviso al familiar de cada pago.
- Escudo general contra llamadas y cobros falsos (fuera de alcance en el plan de AURA).

### Demo (3 min)
1. Caja de Don Pepe: "$85" → push CoDi a Don Roberto.
2. AURA: "Este cobro sí es de Don Pepe…" → Don Roberto acepta en su banco → webhook → "Listo, pagaste 85".
3. Segundo cobro: Don Roberto dice "que lo pague mi hija" → push a la hija → paga → "Tu hija ya pagó".
4. Cobro falso desde otra cuenta → AURA: "No reconozco este cobro. No lo aceptes."

### Criterios
| Criterio | Peso | Argumento |
|---|---|---|
| CoDi/pey | 30% | Push, QR, webhooks firmados, conciliación, re-cobro a un tercero. Cobros reales en vivo |
| Impacto | 25% | El grupo que la transición a lo digital deja atrás y el más atacado por fraude. Llega justo con la ley y la homologación de Banxico |
| Ejecución | 15% | Agente de accesibilidad ya construido + backend con máquina de estados |
| UX | 15% | Modo Simple, voz, tarjeta de familiar, Nielsen ya documentado |
| Originalidad | 15% | Primer proyecto del lado del **pagador**: confianza en el cobro y un familiar como respaldo |

## 6. Tres pruebas en teléfono real antes de comprometernos

1. **Dentro de la app del banco:** con el servicio de AURA activo, ¿el banco bloquea o cierra la sesión? ¿AURA ve la pantalla de confirmación o le llega vacía (cambio de Android de dic 2025, AURA no declara `isAccessibilityTool`)? Si falla, la guía dentro del banco queda fuera, y el núcleo A + B sigue en pie.
2. **La notificación del push CoDi:** ¿el `NotificationListenerService` de AURA recibe el texto con monto y nombre del comercio? **A depende de esto.** Si no trae datos, AURA verifica por teléfono, monto y tiempo, o pregunta "¿acabas de comprar algo de 85 pesos?".
3. **El cobro de $0.01 con pey** (push + webhook). Todo depende de esto.

## Fuentes
- [Infobae: Ley de pagos digitales, casos con efectivo](https://www.infobae.com/mexico/2026/11/10/ley-de-pagos-digitales-gobierno-de-mexico-permitira-el-uso-de-efectivo-en-los-siguientes-casos/)
- [Maines: ¿prohíben el efectivo?](https://maines.com.mx/blog/radar-fiscal-107-ley-pagos-digitales-efectivo)
- [Xataka: Banxico homologa apps bancarias](https://www.xataka.com.mx/banca-digital/banxico-quiere-que-hacer-transferencia-celular-sea-igual-facil-importar-banco)
- [SIDOF 17-06-2026](https://sidof.segob.gob.mx/notas/5790863)
- [DPL News: ¿Por qué fracasó CoDi?](https://dplnews.com/por-que-fracaso-codi-pagos-qr-mexico/)
- [Expansión: México quiere emular a Brasil](https://expansion.mx/economia/2026/09/29/mexico-quiere-emular-a-brasil-y-masificar-en-un-ano-los-pagos-digitales)
- [Forbes: estudio Banxico sobre CoDi y pandemia](https://forbes.com.mx/?p=1227330)
- [CNBV: Boletín IF 16 2023 (ENIF)](https://www.gob.mx/cms/uploads/attachment/file/813493/Boletin_IF_16_2023.pdf)
- [Publimetro: pensión deja el efectivo](https://www.publimetro.com.mx/noticias/2026/03/19/adulto-mayor-tu-pension-deja-el-efectivo/)
- [El Imparcial: adultos mayores y fraudes (Condusef)](https://www.elimparcial.com/dinero/2026/04/13/adultos-mayores-concentran-3-de-cada-10-denuncias-bancarias-por-fraude-condusef-alerta-que-los-principales-agresores-suelen-estar-en-casa/)
- [El Imparcial: fraude bancario +18%](https://www.elimparcial.com/dinero/2026/08/27/fraude-bancario-en-mexico-aumenta-18-y-las-llamadas-siguen-siendo-una-de-las-principales-vias-de-engano-alerta-la-condusef/)
- [Android Developers: accesibilidad y malware (dic 2025)](https://android-developers.googleblog.com/2025/12/enhancing-android-security-stop-malware.html)
