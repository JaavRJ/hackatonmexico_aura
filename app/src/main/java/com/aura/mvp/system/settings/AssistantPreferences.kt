package com.aura.mvp.system.settings

import android.content.Context
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimplifyLevel

/** Persistent choices shared by the activity and the floating assistant. */
class AssistantPreferences(context: Context) {
    private val store = context.getSharedPreferences("assistant_preferences", Context.MODE_PRIVATE)
    var turbo: Boolean
        get() = store.getBoolean("turbo", false)
        set(value) { store.edit().putBoolean("turbo", value).apply() }
    var messagingApp: String
        get() = store.getString("messaging_app", "Preguntar siempre") ?: "Preguntar siempre"
        set(value) { store.edit().putString("messaging_app", value).apply() }
    var spokenResults: Boolean
        get() = store.getBoolean("spoken_results", true)
        set(value) { store.edit().putBoolean("spoken_results", value).apply() }
    var silenceSeconds: Int
        get() = store.getInt("silence_seconds", 5).coerceIn(3, 10)
        set(value) { store.edit().putInt("silence_seconds", value.coerceIn(3, 10)).apply() }
    /** Dónde se entienden las peticiones (Fase 2). Se guarda por nombre; un valor desconocido vuelve al predeterminado. */
    var modelPreference: ModelPreference
        get() = ModelPreference.entries.firstOrNull { it.name == store.getString("model_preference", null) }
            ?: ModelPreference.LOCAL_AND_CLOUD
        set(value) { store.edit().putString("model_preference", value.name).apply() }
    /** Descargar el modelo local solo con Wi-Fi (predeterminado: sí). */
    var wifiOnlyDownload: Boolean
        get() = store.getBoolean("wifi_only_download", true)
        set(value) { store.edit().putBoolean("wifi_only_download", value).apply() }
    /** Fase 5: mostrar la tarjeta de respuestas sugeridas al llegar un mensaje (predeterminado: sí; sin acceso a notificaciones no hace nada). */
    var suggestReplies: Boolean
        get() = store.getBoolean("suggest_replies", true)
        set(value) { store.edit().putBoolean("suggest_replies", value).apply() }
    /**
     * Fase 4: familiar para la tarjeta roja «Pedir ayuda a mi familia» del modo Simple: (nombre, teléfono),
     * o null si falta alguno de los dos. Guardar null lo borra.
     */
    var familyContact: Pair<String, String>?
        get() {
            val name = store.getString("family_name", null)?.trim().orEmpty()
            val phone = store.getString("family_phone", null)?.trim().orEmpty()
            return if (name.isEmpty() || phone.isEmpty()) null else name to phone
        }
        set(value) {
            store.edit()
                .putString("family_name", value?.first?.trim())
                .putString("family_phone", value?.second?.trim())
                .apply()
        }
    /** Fase 4: «Qué tan simple» en el modo Simple. Se guarda por nombre; un valor desconocido vuelve a Tarjetas. */
    var simplifyLevel: SimplifyLevel
        get() = SimplifyLevel.entries.firstOrNull { it.name == store.getString("simplify_level", null) }
            ?: SimplifyLevel.CARDS
        set(value) { store.edit().putString("simplify_level", value.name).apply() }
}
