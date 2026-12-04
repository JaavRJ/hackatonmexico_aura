package com.aura.spike.gestos

import android.content.Context
import com.aura.spike.gestos.gesture.ConfigGestos
import com.aura.spike.gestos.gesture.Rasgo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Persistencia simple (SharedPreferences) de la configuracion calibrada. */
object Ajustes {
    private const val PREFS = "ajustes_gestos"

    fun cargar(ctx: Context): ConfigGestos {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = ConfigGestos()
        return ConfigGestos(
            umbralIzquierda = p.getFloat("umbralIzq", d.umbralIzquierda),
            umbralDerecha = p.getFloat("umbralDer", d.umbralDerecha),
            umbralBoca = p.getFloat("umbralBoca", d.umbralBoca),
            umbralCejas = p.getFloat("umbralCejas", d.umbralCejas),
            terceroEs = runCatching { Rasgo.valueOf(p.getString("tercero", d.terceroEs.name)!!) }.getOrDefault(d.terceroEs),
            sostenMs = p.getLong("sostenMs", d.sostenMs),
            refractarioMs = p.getLong("refractarioMs", d.refractarioMs),
            invertirLados = p.getBoolean("invertir", d.invertirLados),
        )
    }

    fun guardar(ctx: Context, c: ConfigGestos) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("umbralIzq", c.umbralIzquierda)
            .putFloat("umbralDer", c.umbralDerecha)
            .putFloat("umbralBoca", c.umbralBoca)
            .putFloat("umbralCejas", c.umbralCejas)
            .putString("tercero", c.terceroEs.name)
            .putLong("sostenMs", c.sostenMs)
            .putLong("refractarioMs", c.refractarioMs)
            .putBoolean("invertir", c.invertirLados)
            .apply()
    }
}

/**
 * Escribe resultados en getExternalFilesDir(null)/resultados_gestos.csv.
 * Recuperar con: adb pull /sdcard/Android/data/com.aura.spike.gestos/files/resultados_gestos.csv
 */
class CsvResultados(ctx: Context) {
    private val archivo = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "resultados_gestos.csv")
    private val fecha = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun fila(
        tipo: String,
        modo: String,
        gesto: String = "",
        fps: Float = 0f,
        latMediaMs: Float = 0f,
        latP95Ms: Float = 0f,
        eventos: Int = 0,
        eventosPorMin: Float = 0f,
        duracionS: Float = 0f,
        falsosPositivos: Int = -1,
        pctConRostro: Float = -1f,
        descartados: Long = -1,
        pausas: Int = 0,
        notas: String = "",
    ) {
        try {
            if (!archivo.exists() || archivo.length() == 0L) {
                archivo.writeText(
                    "fecha,tipo,modo,gesto,fps,lat_media_ms,lat_p95_ms,eventos,eventos_por_min,duracion_s," +
                        "falsos_positivos,pct_cuadros_con_rostro,cuadros_descartados,pausas,notas\n",
                )
            }
            val num = String.format(
                Locale.US, "%.1f,%.1f,%.1f,%d,%.2f,%.1f,%d,%.1f,%d,%d",
                fps, latMediaMs, latP95Ms, eventos, eventosPorMin, duracionS, falsosPositivos, pctConRostro, descartados, pausas,
            )
            val linea = listOf(csv(fecha.format(Date())), csv(tipo), csv(modo), csv(gesto)).joinToString(",") +
                ",$num,${csv(notas)}\n"
            archivo.appendText(linea)
        } catch (t: Throwable) {
            android.util.Log.e(TAG, "No se pudo escribir el CSV", t)
        }
    }

    /** Entrecomillado RFC 4180: comillas dobles, y las comillas internas se duplican. */
    private fun csv(t: String) = "\"" + t.replace("\"", "\"\"") + "\""

    val ruta: String get() = archivo.absolutePath
}
