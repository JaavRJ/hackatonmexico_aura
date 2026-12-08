package com.aura.mvp.payments.ui

import android.content.Context

enum class Role { PAGADOR, TUTOR }

/** Almacén clave-valor mínimo; permite probar [RolePrefs] sin Android. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/** Rol (pagador/tutor) y celular de 10 dígitos de quien usa AURA Pay. Sin rol guardado = primera vez. */
class RolePrefs(private val store: KeyValueStore) {
    val role: Role? get() = store.getString(KEY_ROLE)?.let { n -> Role.values().firstOrNull { it.name == n } }
    val celular: String? get() = store.getString(KEY_CELULAR)
    val isConfigured: Boolean get() = role != null && celular != null

    /** Guarda rol y celular. Devuelve false (sin guardar nada) si el celular no son exactamente 10 dígitos. */
    fun save(role: Role, celular: String): Boolean {
        val c = normalizeCelular(celular) ?: return false
        store.putString(KEY_ROLE, role.name)
        store.putString(KEY_CELULAR, c)
        return true
    }

    fun clear() { store.remove(KEY_ROLE); store.remove(KEY_CELULAR) }

    companion object {
        private const val KEY_ROLE = "role"
        private const val KEY_CELULAR = "celular"

        /** Quita espacios y guiones; null si no quedan exactamente 10 dígitos. */
        fun normalizeCelular(raw: String): String? {
            val c = raw.filter { it != ' ' && it != '-' }
            return c.takeIf { it.length == 10 && it.all { ch -> ch in '0'..'9' } }
        }

        fun from(context: Context): RolePrefs {
            val sp = context.applicationContext.getSharedPreferences("aura_pay_role", Context.MODE_PRIVATE)
            return RolePrefs(object : KeyValueStore {
                override fun getString(key: String) = sp.getString(key, null)
                override fun putString(key: String, value: String) { sp.edit().putString(key, value).apply() }
                override fun remove(key: String) { sp.edit().remove(key).apply() }
            })
        }
    }
}
