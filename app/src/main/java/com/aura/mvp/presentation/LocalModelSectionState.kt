package com.aura.mvp.presentation

import com.aura.mvp.engine.contracts.LocalModelStatus
import java.util.Locale

/** Textos de la sección «Usar AURA sin internet». Sin tecnicismos: al «modelo» se le llama «ayudante». */
object LocalModelTexts {
    const val TITLE = "Usar AURA sin internet"
    fun explanation(size: String) = "AURA puede entender peticiones sencillas sin internet si descargas su ayudante ($size)."
    const val NOT_DOWNLOADED = "El ayudante todavía no está descargado."
    const val VERIFYING = "Comprobando el archivo…"
    const val READY = "Listo. AURA ya puede entender peticiones sencillas sin internet."
    fun download(size: String) = "Descargar ($size)"
    const val DOWNLOAD_AGAIN = "Descargar de nuevo"
    const val FAILED_RETRYABLE = "No se pudo descargar el ayudante. Revisa tu conexión e inténtalo de nuevo; seguirá donde se quedó."
    const val FAILED_WIFI_HINT = " Si elegiste «Solo con Wi-Fi», conéctate a una red Wi-Fi."
    const val FAILED_FINAL = "El archivo descargado no sirve. Hay que descargarlo otra vez."
    const val START_DOWNLOAD = "Empezar descarga"
    const val NOT_NOW = "Ahora no"
    const val WIFI_ONLY = "Solo con Wi-Fi"
    const val CANCEL = "Cancelar"
    const val RETRY = "Intentar de nuevo"
    const val DELETE = "Borrar ayudante"
    const val DELETE_CONFIRM = "Sí, borrar"
    const val KEEP = "No, conservarlo"
    const val DELETE_TITLE = "¿Borrar el ayudante?"
    const val PROGRESS_DESCRIPTION = "Progreso de la descarga"
    const val CHOICE_TITLE = "¿Dónde entiende AURA tus peticiones?"
    const val CLOUD_AND_PHONE = "Teléfono y nube"
    const val CLOUD_AND_PHONE_HELP = "Con internet, AURA entiende todo en la nube. Sin internet, usa el ayudante del teléfono para peticiones sencillas."
    const val PHONE_ONLY = "Solo en el teléfono"
    const val PHONE_ONLY_HELP = "Nada sale de tu teléfono, pero AURA solo puede abrir aplicaciones."
    const val PHONE_ONLY_REASON = "Para elegir esta opción, primero descarga el ayudante."
    const val REVERTED = "El ayudante ya no está en el teléfono, así que AURA volvió a «Teléfono y nube»."

    fun downloading(percentBucket: Int) = "Descargando el ayudante… $percentBucket %"
    fun downloadDetail(downloaded: String, total: String, percent: Int) = "$downloaded de $total ($percent %)"
    fun freeSpace(free: String) = "Tu teléfono tiene $free libres."
    fun notEnoughSpace(free: String, needed: String) =
        "Tu teléfono tiene $free libres y el ayudante necesita $needed. Libera espacio antes de descargar."
    fun deleteBody(size: String) = "Se liberarán $size de espacio en tu teléfono. Podrás descargarlo de nuevo cuando quieras."
}

/** Lo que la pantalla muestra y permite según el estado del ayudante. Sin dependencias de Android. */
data class LocalModelUi(
    /** Texto de estado para la región viva: cambia solo cada 10 % mientras descarga. */
    val label: String,
    /** «1.3 de 2.6 GB (53 %)»; solo al descargar. Se actualiza seguido, sin región viva. */
    val detail: String? = null,
    /** Avance exacto 0..1 para dibujar la barra; null si no hay descarga. */
    val progress: Float? = null,
    /** Avance en pasos de 10 % para la semántica de accesibilidad; null si no hay descarga. */
    val progressStep: Float? = null,
    val canDownload: Boolean = false,
    val canCancel: Boolean = false,
    val canDelete: Boolean = false,
    val canRetry: Boolean = false,
    val isInstalled: Boolean = false
)

object LocalModelLogic {
    private const val GB = 1_000_000_000.0

    /** «2.6» con punto decimal, como en el resto de los textos. */
    fun formatGb(bytes: Long): String = String.format(Locale.US, "%.1f", bytes.coerceAtLeast(0L) / GB)

    fun formatSize(bytes: Long): String = formatGb(bytes) + " GB"

    fun percent(downloaded: Long, total: Long): Int =
        if (total <= 0L) 0 else (downloaded.coerceIn(0L, total) * 100 / total).toInt()

    fun ui(status: LocalModelStatus, specBytes: Long, wifiOnly: Boolean = false): LocalModelUi = when (status) {
        LocalModelStatus.NotDownloaded ->
            LocalModelUi(LocalModelTexts.NOT_DOWNLOADED, canDownload = true)
        is LocalModelStatus.Downloading -> {
            val total = if (status.totalBytes > 0L) status.totalBytes else specBytes
            val percent = percent(status.downloadedBytes, total)
            val step = percent / 10 * 10
            LocalModelUi(
                label = LocalModelTexts.downloading(step),
                detail = LocalModelTexts.downloadDetail(formatGb(status.downloadedBytes), formatSize(total), percent),
                progress = percent / 100f,
                progressStep = step / 100f,
                canCancel = true
            )
        }
        LocalModelStatus.Verifying -> LocalModelUi(LocalModelTexts.VERIFYING)
        LocalModelStatus.Downloaded, LocalModelStatus.Loading, is LocalModelStatus.Ready ->
            LocalModelUi(LocalModelTexts.READY, canDelete = true, isInstalled = true)
        is LocalModelStatus.Failed ->
            if (status.retryable) LocalModelUi(
                LocalModelTexts.FAILED_RETRYABLE + if (wifiOnly) LocalModelTexts.FAILED_WIFI_HINT else "",
                canRetry = true
            ) else LocalModelUi(LocalModelTexts.FAILED_FINAL, canDownload = true)
    }

    /** «Solo en el teléfono» se habilita cuando el ayudante ya está en el teléfono (comprobándose cuenta, como en la política). */
    fun canChooseLocalOnly(status: LocalModelStatus): Boolean = when (status) {
        LocalModelStatus.Verifying, LocalModelStatus.Downloaded, LocalModelStatus.Loading, is LocalModelStatus.Ready -> true
        else -> false
    }

    fun hasEnoughSpace(freeBytes: Long, neededBytes: Long): Boolean = freeBytes >= neededBytes

    /**
     * Si la persona eligió «Solo en el teléfono» y el ayudante ya no está, hay que volver a «Teléfono y nube».
     * [hadModel]: ya se vio el ayudante en el teléfono en esta pantalla; evita revertir por el `NotDownloaded`
     * inicial mientras el gestor aún detecta un archivo ya presente.
     */
    fun shouldRevertToCloud(localOnly: Boolean, status: LocalModelStatus, hadModel: Boolean): Boolean =
        localOnly && (status is LocalModelStatus.Failed || (status == LocalModelStatus.NotDownloaded && hadModel))
}
