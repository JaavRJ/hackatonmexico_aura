package com.aura.mvp.payments.external

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Textos en español sencillo (puros, con prueba unitaria). */
object QrForwardMessages {
    fun ofrecer(respaldo: String?) = "¿Se lo mando a ${nombre(respaldo)}?"

    fun instrucciones(respaldo: String?) =
        "Hola ${nombre(respaldo)}, necesito que pagues este cobro. " +
            "Guarda la imagen del código QR. Abre la app de tu banco, entra a pagar con QR " +
            "y elige cargar la imagen desde la galería. Cuando pagues, respóndeme \"listo\"."

    fun enviado(respaldo: String?) = "Listo, se lo mandé a ${nombre(respaldo)}. Cuando pague, te aviso."

    fun sinWhatsApp() = "No pude abrir WhatsApp. Elige otra aplicación para mandar el código."

    private fun nombre(r: String?) = r?.takeIf { it.isNotBlank() } ?: "tu respaldo"
}

/**
 * PAY-016: cuando /api/pay/scan responde `conocido: false`, la UI muestra [QrForwardMessages.ofrecer]
 * y, si el usuario acepta, llama [offer] para compartir la imagen del QR por WhatsApp.
 */
object ExternalQrForwarder {
    private const val WHATSAPP = "com.whatsapp"

    /** Pinta [qrString] como PNG (10 px por módulo, margen de 4 módulos). */
    fun render(qrString: String, scale: Int = 10, quiet: Int = 4): Bitmap {
        val q = QrEncoder.encode(qrString)
        val px = (q.size + quiet * 2) * scale
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint().apply { color = Color.BLACK; isAntiAlias = false }
        for (y in 0 until q.size) for (x in 0 until q.size) if (q.modules[y][x]) {
            val l = ((x + quiet) * scale).toFloat()
            val t = ((y + quiet) * scale).toFloat()
            c.drawRect(l, t, l + scale, t + scale, p)
        }
        return bmp
    }

    /** Guarda la imagen en la galería (MediaStore; sin permisos desde Android 10) y devuelve su Uri, o null. */
    @Suppress("DEPRECATION")
    fun save(context: Context, bmp: Bitmap): Uri? = try {
        val name = "aura-qr-${System.currentTimeMillis()}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AURA")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            uri?.also { u -> context.contentResolver.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        } else {
            // Android 9: requiere permiso de almacenamiento; si falta, devuelve null.
            MediaStore.Images.Media.insertImage(context.contentResolver, bmp, name, null)?.let(Uri::parse)
        }
    } catch (_: Exception) {
        null
    }

    /** Intent de compartir imagen + instrucciones. [whatsApp] = true lo dirige a WhatsApp. */
    fun shareIntent(uri: Uri, text: String, whatsApp: Boolean): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (whatsApp) setPackage(WHATSAPP)
        }

    /**
     * Comparte el QR con el respaldo. Devuelve el texto para decir al usuario.
     * WhatsApp primero; si no está instalado, selector del sistema. WhatsApp pide elegir el contacto.
     */
    fun offer(context: Context, qrString: String, respaldo: String?): String {
        val uri = save(context, render(qrString))
        val text = QrForwardMessages.instrucciones(respaldo)
        if (uri == null) { share(context, Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }); return QrForwardMessages.sinWhatsApp() }
        return try {
            context.startActivity(shareIntent(uri, text, whatsApp = true))
            QrForwardMessages.enviado(respaldo)
        } catch (_: Exception) {
            share(context, shareIntent(uri, text, whatsApp = false))
            QrForwardMessages.sinWhatsApp()
        }
    }

    private fun share(context: Context, intent: Intent) {
        val chooser = Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
    }
}
