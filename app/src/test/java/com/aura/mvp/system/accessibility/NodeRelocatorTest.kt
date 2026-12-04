package com.aura.mvp.system.accessibility

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NodeRelocatorTest {
    private val target = ScreenNode(
        "n3", text = "Buscar", className = "EditText", viewIdResourceName = "app:id/search",
        isEditable = true, isClickable = true, bounds = listOf(0, 100, 500, 160), treePath = listOf(0, 1, 2)
    )
    private val original = listOf(target, ScreenNode("n1", text = "Otra cosa", className = "TextView"))

    @Test fun `halla el nodo movido con el mismo padre`() {
        val moved = target.copy(nodeId = "n9", bounds = listOf(0, 900, 500, 960), treePath = listOf(0, 1, 5))
        assertEquals("n9", NodeRelocator.find(target, listOf(original[1], moved), original)?.nodeId)
    }

    @Test fun `halla el nodo movido con otro padre pero limites cercanos`() {
        val moved = target.copy(nodeId = "n9", bounds = listOf(0, 160, 500, 220), treePath = listOf(0, 2, 1, 0))
        assertEquals("n9", NodeRelocator.find(target, listOf(moved), original)?.nodeId)
    }

    @Test fun `sin ancla no reubica`() {
        val far = target.copy(nodeId = "n9", bounds = listOf(0, 1500, 500, 1560), treePath = listOf(3, 4, 5, 6))
        assertNull(NodeRelocator.find(target, listOf(far), original))
    }

    @Test fun `con dos coincidencias vivas no adivina`() {
        assertNull(NodeRelocator.find(target, listOf(target.copy(nodeId = "a"), target.copy(nodeId = "b")), original))
    }

    @Test fun `si en la lectura original ya era ambiguo no reubica`() {
        val twin = target.copy(nodeId = "n7", treePath = listOf(0, 1, 3))
        assertNull(NodeRelocator.find(target, listOf(target.copy(nodeId = "a")), original + twin))
    }

    @Test fun `sin coincidencia, deshabilitado o sin identidad devuelve null (no se pudo reubicar)`() {
        assertNull(NodeRelocator.find(target, listOf(target.copy(text = "Otro")), original))
        assertNull(NodeRelocator.find(target, listOf(target.copy(isEnabled = false)), original))
        val anon = ScreenNode("n1", className = "View", isClickable = true)
        assertNull(NodeRelocator.find(anon, listOf(anon.copy(nodeId = "n2")), listOf(anon)))
    }

    @Test fun `la lectura nunca elige el paquete de AURA`() {
        val own = "com.aura.mvp"
        assertEquals("com.instagram", ScreenPackagePicker.pick(own, true, listOf(own, "com.instagram"), own))
        assertEquals("com.youtube", ScreenPackagePicker.pick("com.youtube", true, listOf(own, "com.youtube"), own))
        assertNull(ScreenPackagePicker.pick(own, true, listOf(own), own))
        assertEquals("com.instagram", ScreenPackagePicker.pick("com.youtube", false, listOf("com.instagram", own), own))
    }
}
