package com.aura.mvp.engine.simple

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimpleIconsTest {

    private fun appDir(): File {
        val here = File("").absoluteFile
        return if (File(here, "src/main").isDirectory) here else File(here, "app")
    }

    @Test fun cadaClaveDelCatalogoTieneIcono() {
        val drawables = File(appDir(), "src/main/res/drawable")
        for ((key, res) in SimpleIcons.CATALOG) {
            assertNotEquals(0, res, "la clave $key no tiene recurso")
            assertTrue(File(drawables, "ic_simple_$key.xml").isFile, "falta ic_simple_$key.xml")
        }
        val unicos = SimpleIcons.CATALOG.values.toSet()
        assertEquals(SimpleIcons.CATALOG.size, unicos.size, "dos claves comparten el mismo drawable")
        for (extra in listOf("ic_simple_default_option", "ic_simple_default_screen", "ic_simple_help", "ic_check")) {
            assertTrue(File(drawables, "$extra.xml").isFile, "falta $extra.xml")
        }
        assertNotEquals(0, SimpleIcons.DEFAULT_OPTION)
        assertNotEquals(0, SimpleIcons.DEFAULT_SCREEN)
        assertNotEquals(0, SimpleIcons.HELP)
    }

    @Test fun iconoDesconocidoUsaElGenerico() {
        assertEquals(SimpleIcons.DEFAULT_OPTION, SimpleIcons.optionIcon(null))
        assertEquals(SimpleIcons.DEFAULT_OPTION, SimpleIcons.optionIcon("no-existe"))
        assertEquals(SimpleIcons.DEFAULT_SCREEN, SimpleIcons.screenIcon(null))
        assertEquals(SimpleIcons.DEFAULT_SCREEN, SimpleIcons.screenIcon("no-existe"))
        assertEquals(SimpleIcons.CATALOG.getValue("alarma"), SimpleIcons.optionIcon("alarma"))
        assertEquals(SimpleIcons.CATALOG.getValue("reloj"), SimpleIcons.screenIcon("reloj"))
    }

    @Test fun ningunTextoVisibleLlevaEmoji() {
        fun emoji(c: Int) = c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c == 0xFE0F || c in 0x2190..0x21FF || c in 0x2B00..0x2BFF
        val main = File(appDir(), "src/main/java/com/aura/mvp")
        val dirs = listOf(File(main, "presentation"), File(main, "ui/simple"))
        val culpables = mutableListOf<String>()
        for (dir in dirs) {
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
                f.readLines().forEachIndexed { i, line ->
                    if (line.codePoints().anyMatch { emoji(it) }) culpables += "${f.name}:${i + 1}"
                }
            }
        }
        assertTrue(culpables.isEmpty(), "emojis en: $culpables")
    }
}
