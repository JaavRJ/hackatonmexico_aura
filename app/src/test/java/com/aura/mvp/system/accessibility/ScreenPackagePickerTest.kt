package com.aura.mvp.system.accessibility

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ScreenPackagePickerTest {
    @Test fun `el paquete de la app nunca es el de AURA`() {
        val own = "com.aura.mvp"
        assertEquals("com.instagram", ScreenPackagePicker.pick(own, true, listOf(own, "com.instagram"), own))
        assertEquals("com.youtube", ScreenPackagePicker.pick("com.youtube", true, listOf(own, "com.youtube"), own))
        assertNull(ScreenPackagePicker.pick(own, true, listOf(own), own))
        assertEquals("com.instagram", ScreenPackagePicker.pick("com.youtube", false, listOf("com.instagram", own), own))
    }
}
