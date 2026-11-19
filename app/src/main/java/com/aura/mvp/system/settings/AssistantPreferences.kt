package com.aura.mvp.system.settings

import android.content.Context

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
}
