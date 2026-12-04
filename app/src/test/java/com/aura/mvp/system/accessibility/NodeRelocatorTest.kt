package com.aura.mvp.system.accessibility

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NodeRelocatorTest {
    private val target = ScreenNode(
        "n3", text = "Buscar", className = "android.widget.EditText", viewIdResourceName = "app:id/search",
        isEditable = true, isClickable = true, bounds = listOf(0, 0, 10, 10), treePath = listOf(0, 1)
    )

    @Test fun `halla el nodo movido si es unico`() {
        val moved = target.copy(nodeId = "n9", bounds = listOf(0, 50, 10, 60), treePath = listOf(0, 2, 4))
        val other = target.copy(nodeId = "n1", text = "Otra cosa")
        assertEquals("n9", NodeRelocator.find(target, listOf(other, moved))?.nodeId)
    }

    @Test fun `con dos coincidencias no adivina`() {
        assertNull(NodeRelocator.find(target, listOf(target.copy(nodeId = "a"), target.copy(nodeId = "b"))))
    }

    @Test fun `sin ninguna coincidencia o deshabilitado devuelve null`() {
        assertNull(NodeRelocator.find(target, listOf(target.copy(text = "Otro"))))
        assertNull(NodeRelocator.find(target, listOf(target.copy(isEnabled = false))))
    }

    @Test fun `un nodo sin identidad no se reubica`() {
        val anon = ScreenNode("n1", className = "android.view.View", isClickable = true)
        assertNull(NodeRelocator.find(anon, listOf(anon.copy(nodeId = "n2"))))
    }

    @Test fun `la lectura nunca elige el paquete de AURA`() {
        val own = "com.aura.mvp"
        assertEquals("com.instagram", ScreenPackagePicker.pick(own, true, listOf(own, "com.instagram"), own))
        assertEquals("com.youtube", ScreenPackagePicker.pick("com.youtube", true, listOf(own, "com.youtube"), own))
        assertNull(ScreenPackagePicker.pick(own, true, listOf(own), own))
        assertEquals("com.instagram", ScreenPackagePicker.pick("com.youtube", false, listOf("com.instagram", own), own))
    }
}
