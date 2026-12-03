package com.aura.mvp.engine.local

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.aura.mvp.R
import com.aura.mvp.engine.contracts.LocalModelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Servicio en primer plano (tipo `dataSync`) que mantiene viva la app durante la descarga y muestra la
 * notificación con progreso y «Cancelar». No descarga nada por sí mismo: observa el estado de
 * [DefaultLocalModelManager], que es quien corre la descarga. Se detiene solo al terminar.
 *
 * No pide `POST_NOTIFICATIONS`: sin el permiso la descarga sigue igual (en Android 13+ el aviso de
 * primer plano aparece en el administrador de tareas). El permiso lo pide la pantalla de configuración.
 */
class ModelDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        // Android exige startForeground pocos segundos después de startForegroundService.
        try {
            showForeground(buildProgress(0L, 0L))
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException / SecurityException: la descarga sigue en el gestor.
            Timber.w("ModelDownloadService: no se pudo pasar a primer plano (%s)", e.javaClass.simpleName)
            stopSelf()
            return START_NOT_STICKY
        }

        val manager = LocalModels.peek()
        if (intent?.action == ACTION_CANCEL) {
            manager?.cancelDownload()
            finish(null)
            return START_NOT_STICKY
        }
        if (manager == null || manager.status.value.let { it !is LocalModelStatus.Downloading && it != LocalModelStatus.Verifying }) {
            // Proceso reiniciado o descarga ya terminada: no hay nada que mantener vivo.
            finish(null)
            return START_NOT_STICKY
        }
        observer?.cancel()
        observer = scope.launch {
            manager.status.collect { status ->
                when (status) {
                    is LocalModelStatus.Downloading -> notify(NOTIFICATION_ID, buildProgress(status.downloadedBytes, status.totalBytes))
                    LocalModelStatus.Verifying -> notify(NOTIFICATION_ID, buildVerifying())
                    LocalModelStatus.Downloaded, is LocalModelStatus.Ready -> finish(buildFinal(getString(R.string.model_download_done), ok = true))
                    is LocalModelStatus.Failed -> finish(buildFinal(status.reason, ok = false))
                    else -> finish(null) // cancelada o borrada
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: el tiempo máximo de `dataSync` se agotó. La descarga se pausa y el `.part` se conserva. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Timber.w("ModelDownloadService: tiempo de primer plano agotado; se pausa la descarga")
        LocalModels.peek()?.cancelDownload()
        finish(buildFinal(getString(R.string.model_download_paused), ok = false))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun finish(finalNotification: Notification?) {
        observer?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (finalNotification != null) notify(FINAL_NOTIFICATION_ID, finalNotification)
        stopSelf()
    }

    private fun showForeground(notification: Notification) {
        // minSdk 28: el tipo de primer plano solo existe desde la API 29.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(id: Int, notification: Notification) {
        try {
            getSystemService(NotificationManager::class.java).notify(id, notification)
        } catch (e: SecurityException) {
            Timber.d("ModelDownloadService: sin permiso para notificar")
        }
    }

    private fun buildProgress(done: Long, total: Long): Notification {
        val cancel = PendingIntent.getService(
            this, 0,
            Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.model_download_title))
            .setContentText(if (total > 0) getString(R.string.model_download_progress, pct) else getString(R.string.model_download_starting))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, getString(R.string.model_download_cancel), cancel)
        if (total > 0) builder.setProgress(100, pct, false) else builder.setProgress(0, 0, true)
        return builder.build()
    }

    private fun buildVerifying(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.model_download_title))
            .setContentText(getString(R.string.model_download_verifying))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()

    private fun buildFinal(text: String, ok: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(getString(R.string.model_download_title))
            .setContentText(text)
            .setAutoCancel(true)
            .build()

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.model_download_channel_name), NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_ID = "model_download"
        const val ACTION_CANCEL = "com.aura.mvp.action.CANCEL_MODEL_DOWNLOAD"
        private const val NOTIFICATION_ID = 4201
        private const val FINAL_NOTIFICATION_ID = 4202
    }
}
