package com.aura.mvp.system.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.ReplySender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Envía la respuesta por la acción «Responder» guardada de la notificación (RemoteInput). */
class RemoteInputReplySender(
    private val context: Context,
    private val actions: ReplyActionStore = ChatNotifications
) : ReplySender {

    override suspend fun send(chat: IncomingChat, text: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val action = actions.actionFor(chat.key)
            val inputs = action?.remoteInputs
            val input = inputs?.firstOrNull { it.allowFreeFormInput }
            val pending = action?.actionIntent
            if (action == null || input == null || pending == null) {
                Timber.d("Sin acción de respuesta para %s", chat.appPackage)
                return@withContext false
            }
            val intent = Intent()
            val results = Bundle().apply { putCharSequence(input.resultKey, text) }
            // Se pasan todos los RemoteInput de la acción; solo se rellena el de texto libre.
            RemoteInput.addResultsToIntent(inputs, intent, results)
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            pending.send(context, 0, intent)
            Timber.d("Respuesta enviada por %s", chat.appPackage)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: PendingIntent.CanceledException) {
            Timber.w("La acción de respuesta de %s fue cancelada", chat.appPackage)
            false
        } catch (e: Exception) {
            Timber.w(e, "Fallo al enviar la respuesta por %s", chat.appPackage)
            false
        }
    }
}
