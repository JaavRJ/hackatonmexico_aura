package com.aura.spike.gestos

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.aura.spike.gestos.gesture.EventoGesto
import com.aura.spike.gestos.gesture.GestureClassifier
import com.aura.spike.gestos.gesture.MetricasVentana
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servicio en primer plano (tipo camera) que corre CameraX + Face Landmarker y el clasificador
 * mientras otra app esta al frente. Debe iniciarse con la Activity visible (regla while-in-use).
 */
class GestosService : LifecycleService() {

    private val main = Handler(Looper.getMainLooper())
    private var detector: DetectorCara? = null
    private var overlay: TextView? = null
    private lateinit var clasificador: GestureClassifier
    private lateinit var csv: CsvResultados

    private val metricas = MetricasVentana(2_000)
    private val eventos = AtomicInteger(0) // solo gestos; la PAUSA va aparte
    private val pausas = AtomicInteger(0)
    private val cuadrosTotal = java.util.concurrent.atomic.AtomicLong(0)
    private val cuadrosConRostro = java.util.concurrent.atomic.AtomicLong(0)
    private var inicioMs = 0L
    private var modoReposo = false
    private var ultimoGesto = "-"
    private var ultimoGestoAt = 0L
    private var detenido = false

    private val tickMuestra = object : Runnable {
        override fun run() {
            val ahora = SystemClock.uptimeMillis()
            val fps = metricas.fps(ahora)
            val dur = (ahora - inicioMs) / 1000f
            Log.i(TAG, "fps=%.1f lat=%.0f/%.0f ms eventos=%d".format(fps, metricas.latenciaMedia(), metricas.latenciaP95(), eventos.get()))
            csv.fila(
                "muestra", modoTexto(), fps = fps, latMediaMs = metricas.latenciaMedia(),
                latP95Ms = metricas.latenciaP95(), eventos = eventos.get(), duracionS = dur,
                pctConRostro = pctRostro(), descartados = descartados(), pausas = pausas.get(),
            )
            actualizarOverlay()
            main.postDelayed(this, 5_000)
        }
    }
    private val tickOverlay = object : Runnable {
        override fun run() {
            actualizarOverlay()
            main.postDelayed(this, 500)
        }
    }
    private val finReposo = Runnable { detenerTodo("fin de la prueba en reposo") }

    override fun onCreate() {
        super.onCreate()
        csv = CsvResultados(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACCION_DETENER) {
            detenerTodo("detenido por el usuario")
            return START_NOT_STICKY
        }
        if (detector != null) return START_NOT_STICKY // ya corriendo

        modoReposo = intent?.getStringExtra(EXTRA_MODO) == MODO_REPOSO
        if (!ponerEnPrimerPlano()) {
            stopSelf()
            return START_NOT_STICKY
        }

        clasificador = GestureClassifier(Ajustes.cargar(this))
        inicioMs = SystemClock.uptimeMillis()
        crearOverlay()
        detector = DetectorCara(this) { r -> alCuadro(r) }.also { d ->
            d.iniciar(this) { error ->
                if (error != null) {
                    ultimoGesto = "ERROR: ${error.javaClass.simpleName}"
                    csv.fila("error", modoTexto(), notas = error.toString())
                    detenerTodo("error al iniciar la camara")
                }
            }
        }
        _corriendo.value = true
        csv.fila("inicio", modoTexto(), notas = "config=${clasificador.config}")
        main.post(tickMuestra)
        main.post(tickOverlay)
        if (modoReposo) main.postDelayed(finReposo, DURACION_REPOSO_MS)
        return START_NOT_STICKY
    }

    private fun pctRostro(): Float {
        val t = cuadrosTotal.get()
        return if (t == 0L) 0f else cuadrosConRostro.get() * 100f / t
    }

    /** Cuadros enviados a MediaPipe que no devolvieron resultado (descartados por estar ocupado). */
    private fun descartados(): Long = ((detector?.cuadrosEnviados?.get() ?: 0L) - cuadrosTotal.get()).coerceAtLeast(0)

    private fun modoTexto() = if (modoReposo) "reposo" else "normal"

    /** Promueve el servicio; devuelve false si el sistema lo impide (permiso o inicio en segundo plano). */
    private fun ponerEnPrimerPlano(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Falta el permiso de camara; el servicio no puede arrancar")
            return false
        }
        return try {
            crearCanal()
            ServiceCompat.startForeground(this, ID_NOTIF, crearNotificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            true
        } catch (t: Exception) {
            // SecurityException (while-in-use) o ForegroundServiceStartNotAllowedException (inicio en segundo plano).
            Log.e(TAG, "No se pudo promover a primer plano", t)
            csv.fila("error", modoTexto(), notas = t.toString())
            false
        }
    }

    private fun crearCanal() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Deteccion de gestos", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun crearNotificacion(): Notification {
        val detener = PendingIntent.getService(
            this, 0,
            Intent(this, GestosService::class.java).setAction(ACCION_DETENER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val abrir = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AURA esta mirando tus gestos")
            .setContentText(if (modoReposo) "Prueba en reposo (5 min)" else "Spike de deteccion activo")
            .setOngoing(true)
            .setContentIntent(abrir)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Detener", detener)
            .build()
    }

    // --- Cuadros y clasificacion (hilo de MediaPipe) ---

    private fun alCuadro(r: ResultadoCuadro) {
        val ahora = SystemClock.uptimeMillis()
        metricas.registrarCuadro(ahora)
        metricas.registrarLatencia(ahora, r.latenciaMs)
        cuadrosTotal.incrementAndGet()
        if (!r.blend.isNullOrEmpty()) cuadrosConRostro.incrementAndGet()
        val ev = clasificador.procesar(r.blend, r.tsMs) ?: return
        if (ev == EventoGesto.PAUSA) {
            // La pausa no es un falso positivo en reposo: se cuenta aparte.
            val np = pausas.incrementAndGet()
            csv.fila("pausa", modoTexto(), gesto = ev.name, duracionS = (ahora - inicioMs) / 1000f, pausas = np)
            main.post {
                ultimoGesto = simbolo(ev)
                ultimoGestoAt = SystemClock.uptimeMillis()
                actualizarOverlay()
            }
            return
        }
        val n = eventos.incrementAndGet()
        val dur = (ahora - inicioMs) / 1000f
        Log.i(TAG, "EVENTO $ev (total=$n, ${"%.1f".format(dur)} s)")
        csv.fila(
            "evento", modoTexto(), gesto = ev.name, fps = metricas.fps(ahora),
            latMediaMs = metricas.latenciaMedia(), latP95Ms = metricas.latenciaP95(),
            eventos = n, eventosPorMin = if (dur > 0) n * 60f / dur else 0f, duracionS = dur,
            pctConRostro = pctRostro(), descartados = descartados(), pausas = pausas.get(),
        )
        main.post {
            ultimoGesto = simbolo(ev)
            ultimoGestoAt = SystemClock.uptimeMillis()
            actualizarOverlay()
        }
    }

    private fun simbolo(e: EventoGesto) = when (e) {
        EventoGesto.IZQUIERDA -> "<< IZQUIERDA"
        EventoGesto.DERECHA -> "DERECHA >>"
        EventoGesto.TERCERO -> "TERCERO (${clasificador.config.terceroEs.etiqueta})"
        EventoGesto.PAUSA -> if (clasificador.pausado) "PAUSA (detenido)" else "PAUSA (reanudado)"
    }

    // --- Overlay ---

    private fun crearOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Sin permiso de superposicion: el servicio corre sin overlay")
            return
        }
        try {
            val tv = TextView(this).apply {
                setTextColor(Color.WHITE)
                setBackgroundColor(0xCC000000.toInt())
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setPadding(16, 8, 16, 8)
                text = "iniciando..."
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                y = 120
            }
            getSystemService(WindowManager::class.java).addView(tv, lp)
            overlay = tv
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudo crear el overlay", t)
        }
    }

    private fun actualizarOverlay() {
        val ahora = SystemClock.uptimeMillis()
        val reciente = ahora - ultimoGestoAt < 1_500
        val dur = (ahora - inicioMs) / 1000
        overlay?.text = buildString {
            append(if (reciente) ultimoGesto else "- (ultimo: $ultimoGesto)")
            append("\nFPS %.1f  lat %.0f ms (p95 %.0f)".format(metricas.fps(ahora), metricas.latenciaMedia(), metricas.latenciaP95()))
            append("\neventos ${eventos.get()}  t=${dur}s")
            if (modoReposo) append("  REPOSO: ${eventos.get()} FP")
            if (clasificador.pausado) append("\nPAUSADO")
        }
    }

    // --- Cierre ---

    private fun detenerTodo(motivo: String) {
        if (detenido) return
        detenido = true
        Log.i(TAG, "Deteniendo: $motivo")
        main.removeCallbacksAndMessages(null)
        val ahora = SystemClock.uptimeMillis()
        val dur = (ahora - inicioMs) / 1000f
        val n = eventos.get()
        if (inicioMs > 0) {
            csv.fila(
                "resumen", modoTexto(), fps = metricas.fps(ahora), latMediaMs = metricas.latenciaMedia(),
                latP95Ms = metricas.latenciaP95(), eventos = n, eventosPorMin = if (dur > 0) n * 60f / dur else 0f,
                duracionS = dur, falsosPositivos = if (modoReposo) n else -1,
                pctConRostro = pctRostro(), descartados = descartados(), pausas = pausas.get(), notas = motivo,
            )
        }
        quitarOverlay()
        detector?.detener()
        detector = null
        _corriendo.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun quitarOverlay() {
        overlay?.let {
            try {
                getSystemService(WindowManager::class.java).removeView(it)
            } catch (_: Throwable) {
            }
        }
        overlay = null
    }

    override fun onDestroy() {
        if (!detenido) detenerTodo("servicio destruido")
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    companion object {
        const val ACCION_DETENER = "com.aura.spike.gestos.DETENER"
        const val EXTRA_MODO = "modo"
        const val MODO_REPOSO = "reposo"
        const val DURACION_REPOSO_MS = 5 * 60 * 1000L
        private const val CANAL = "gestos"
        private const val ID_NOTIF = 4201

        private val _corriendo = MutableStateFlow(false)
        val corriendo: StateFlow<Boolean> = _corriendo

        /** Llamar con la Activity visible (regla while-in-use de la camara en primer plano). */
        fun iniciar(ctx: Context, reposo: Boolean) {
            val i = Intent(ctx, GestosService::class.java)
            if (reposo) i.putExtra(EXTRA_MODO, MODO_REPOSO)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun detener(ctx: Context) {
            ctx.startService(Intent(ctx, GestosService::class.java).setAction(ACCION_DETENER))
        }
    }
}
