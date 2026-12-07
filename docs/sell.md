# Vender (PAY-015)

"Vende la bici en 1,500 a Juan" -> AURA crea un link de pago (`POST /api/charge` con `tipo=link`, PAY-012),
pide la confirmación final ("¿Le envío esto a Juan?"), lo manda por WhatsApp y vigila el cobro.
Al pagarse dice "Ya te pagaron 1500".

## Código
- `payments/sell/SellItem.kt`: `SellParser.parse(texto)` (montos "1,500", "1500", "mil quinientos"), `SellItem.run(usuario, intent, onState)`.
- Interfaces a conectar: `SellMessenger` (envío por WhatsApp, p. ej. envoltorio de `ReplySender`) y `SellConfirmer`
  (confirmación, p. ej. envoltorio de `ReplyDialogs.confirmSend`).
- Sin comprador en la frase devuelve `NeedBuyer` y AURA pregunta "¿A quién le mando el link de pago?".

## Siguiente paso: Marketplace
Publicar el artículo (foto, precio, descripción) en un marketplace y que el link de pago sea la respuesta automática
a los interesados. Hoy solo se manda el link por mensaje a un comprador ya conocido.
