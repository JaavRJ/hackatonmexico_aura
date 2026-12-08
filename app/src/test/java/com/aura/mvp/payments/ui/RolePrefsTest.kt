package com.aura.mvp.payments.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RolePrefsTest {
    private class MemStore : KeyValueStore {
        val m = mutableMapOf<String, String>()
        override fun getString(key: String) = m[key]
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
    }

    @Test fun porDefectoSinRol() {
        val p = RolePrefs(MemStore())
        assertNull(p.role); assertNull(p.celular); assertFalse(p.isConfigured)
    }

    @Test fun guardaYCargaRolYCelular() {
        val s = MemStore()
        assertTrue(RolePrefs(s).save(Role.TUTOR, "55 1234-5678"))
        val p = RolePrefs(s)
        assertEquals(Role.TUTOR, p.role); assertEquals("5512345678", p.celular); assertTrue(p.isConfigured)
    }

    @Test fun celularInvalidoNoSeGuarda() {
        val s = MemStore()
        val p = RolePrefs(s)
        for (bad in listOf("", "123", "55123456789", "55123456ab", "laura")) assertFalse(p.save(Role.PAGADOR, bad))
        assertNull(p.role); assertTrue(s.m.isEmpty())
    }

    @Test fun cambiarRolYClear() {
        val p = RolePrefs(MemStore())
        p.save(Role.PAGADOR, "5512345678"); p.save(Role.TUTOR, "5598765432")
        assertEquals(Role.TUTOR, p.role); assertEquals("5598765432", p.celular)
        p.clear(); assertNull(p.role)
    }
}
