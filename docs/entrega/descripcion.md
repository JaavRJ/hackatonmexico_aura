# AURA Respaldo (nombre por fijar)

**Un toque. AURA hace el resto.**

## El problema
Solo entre 15 % y 21 % de las personas de 60 años o más paga en digital (ENIF). Adultos mayores, adolescentes y personas con poca soltura tecnológica se quedan fuera de la transición al pago digital. 

## La solución
AURA Respaldo resuelve el lado del pagador. Quien necesita pagar no abre ningún banco. Pide el pago a AURA (por voz o con un toque), y una persona de confianza, su "respaldo", lo aprueba con un toque desde su propio celular. Quien cobra recibe su dinero por CoDi y se entera al instante.

Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco.

Ejemplo 2: Roberto pide por voz sus tortillas; un asistente crea el pedido en la tienda de Don Pepe por MCP (solo crea el cobro, no paga), Roberto dice "sí" y Laura aprueba.

Ejemplo: Sofi, de 13 años, escanea el QR de la caja de una tiendita; su mamá Laura aprueba y los dos celulares muestran "¡Pagado!".

## Qué hace
- **Protección:** el abuelo nombra a su respaldo. El alta se verifica con un cobro CoDi de $0.01 que el respaldo debe aprobar.
- **Corresponsal:** el respaldo fija reglas (límite diario, máximo por pago, comercios permitidos). Dentro de la regla el pago va directo; fuera de ella pide permiso.
- **Publica y cobra:** "vende la bici en 1,500" genera un link de pago y vigila el cobro hasta "Ya te pagaron".
- **Verificación anti-fraude:** ante un mensaje tipo "abue, deposítame", AURA manda $0.01 al contacto verdadero para comprobar que es él.

## Uso explícito del API de pey
El backend (FastAPI, `server/app/pey/client.py`) llama a `api.pey.mx` con estos endpoints:
- `POST /codi/pn`: cobro por notificación push CoDi (alta del respaldo, pagos aprobados por el respaldo, verificación de contacto).
- `POST /codi/qr`: cobro con QR CoDi (la caja del comercio).
- `POST /payment-link/create`: links de pago para ventas.
- `GET /transaction/{id}`: consulta del estado de un cobro cuando no llega el webhook.
- **Webhooks firmados (Standard Webhooks)** en `/webhooks/pey/<comercio>`: son la única forma de pasar un pago a `PAGADO`, junto con la consulta anterior.

Como pey no avisa los rechazos, el servidor lleva su propio vencimiento por `expiration`.

## Decisiones de diseño
- **El modelo de lenguaje nunca decide dinero.** Solo entiende la intención ("pide mis tortillas", "cóbrale a Juan"). Montos, reglas y estados los calcula el backend.
- Las claves de pey viven solo en el servidor (`.env` o panel de despliegue), nunca en el APK.

## Estado honesto
- El backend y la lógica completa están probados con `FakePey`, un doble de pey que reproduce los endpoints y envía webhooks firmados.
- El 2026-12-08 se generó y pagó un cobro real de $0.01 contra `api.pey.mx`; falta confirmar el paso a Pagado por webhook. La demo en video indica cuál modo se usa.

## Componente previo
AURA (asistente de accesibilidad para Android, desde septiembre de 2026) es un componente previo. Todo el código de pagos es nuevo desde el 14 de noviembre. Ver `componentes-previos.md`.

## Enlaces
- APK público: [PENDIENTE: URL del APK]
- Backend en vivo: https://auraback-hackatonmexico.onrender.com
- Video (≤ 3 min, cobro CoDi completo): [PENDIENTE: URL del video]
- Repositorio: https://github.com/JaavRJ/hackatonmexico_aura
