# Spike PAY-004 · Leer QR CoDi en Android (desde el código, sin teléfono)

**Estado: NO PROBADO en un teléfono.** Todo lo de abajo sale de leer el código. Los tres puntos de la tarea que pedían prueba real quedan **[SIN VERIFICAR]** hasta que alguien los corra en un dispositivo. Nada de aquí se debe citar como resultado medido.

## 1. Google Code Scanner decodifica el QR de pey → [SIN VERIFICAR]
- Código: `app/src/main/java/com/aura/mvp/payments/scan/QrScanner.kt`. Usa `GmsBarcodeScanning` con `FORMAT_QR_CODE`; devuelve `rawValue` (el texto del QR) o `null` si se canceló o falló.
- No pide permiso de cámara propio (lo gestiona Google Play services). `minSdk 28`, `targetSdk 35`.
- El `qrString` de CoDi es texto plano, así que el `rawValue` es el `qrString` completo. De ahí el servidor saca el `IDC`: `POST /api/pay/scan {usuario, qrString}` lo reconoce por IDC (`conocido: true/false`, ver `docs/demo/guion.md` F2).
- **Riesgo conocido:** el primer uso descarga el módulo del escáner desde Google Play services; sin red y sin el módulo, `startScan()` falla y `onResult(null)`. Plan B: pegar el `qrString` o `POST /api/pay/scan` por `curl`.
- **Para verificarlo:** generar un QR con el `qrString` de ejemplo de `docs/spikes/pey.md` (o crear un cobro en la caja `/static/caja/`), escanearlo desde la app y comprobar que el servidor responde `conocido: true`.

## 2. QR mostrado en pantalla vía `takeScreenshot` → DESCARTADO
- `ScreenCapture.captureScreen()` usa `AccessibilityService.takeScreenshot` (API 30+; con API < 30 devuelve `null`) y ya existe. Pero el **caso 3 ("tomar el QR de la pantalla" y "QR de cualquier comercio") se descartó el 2026-12-09**, así que no se prueba ni se promete.
- Decodificar el bitmap necesitaría un lector de QR aparte (el Code Scanner de arriba solo lee de cámara); no hay uno integrado.

## 3. `NotificationListenerService` recibe WhatsApp de un número que no es contacto → [SIN VERIFICAR]
- Código: `AuraNotificationListener` + `ChatNotificationParser`. Procesa `com.whatsapp`, `com.whatsapp.w4b`, `org.telegram.messenger` y `com.google.android.apps.messaging`.
- Descarta grupos y notificaciones **sin acción de respuesta de texto** (`hasTextReplyAction`).
- Nada en el parser filtra por "es contacto" ni por "no es contacto": el remitente llega como el texto que muestre la notificación (nombre o número). Por lectura, un número desconocido **debería** pasar mientras traiga acción de respuesta; no se probó.
- **Para verificarlo:** dar el acceso a notificaciones a AURA, mandar un WhatsApp desde un número no agendado y ver en logcat (`Timber`) si `onChat` registra el chat.

## 4. `isAccessibilityTool="true"` y bancos → NO APLICA
- `app/src/main/res/xml/accessibility_service_config.xml` **no** declara `isAccessibilityTool`.
- Este flujo no opera apps bancarias: el pagador aprueba el cobro CoDi en su propio banco, sin AURA (`docs/concepto-respaldo.md` §2, punto 2). Por eso el bloqueo de accesibilidad de los bancos no afecta la demo y no se hizo la prueba.

## Decisión
1. QR: usar Google Code Scanner (ya integrado). Falta una corrida real para confirmar `conocido: true`.
2. Captura de pantalla: fuera de alcance (caso 3 descartado).
3. Mensajes de desconocidos: sin confirmar; la verificación de "Juan" en la demo no depende de esto (`POST /api/verify` se dispara por contacto, ver guion F8).
4. Bancos: no aplica.
