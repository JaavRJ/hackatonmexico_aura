package com.aura.mvp.payments

import android.content.Context
import com.aura.mvp.BuildConfig
import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.RespaldoItem
import com.aura.mvp.payments.ui.HttpPaymentsApi
import com.aura.mvp.payments.ui.RolePrefs

/** Construcción de los clientes de pagos. Con `pay.baseUrl` vacío o "fake" se usa [FakePaymentsApi] (sin backend). */
object PaymentsModule {
    /** Usuario de la demo; solo se usa si aún no hay celular guardado en [RolePrefs]. */
    const val USUARIO = "laura"

    /** Usuario de pagos: el celular guardado en RolePrefs, o [USUARIO] si aún no hay. */
    fun resolveUsuario(celular: String?): String = celular?.takeIf { it.isNotBlank() } ?: USUARIO

    fun usuario(context: Context): String = resolveUsuario(RolePrefs.from(context).celular)

    /** Vínculo del tutor (su celular) dentro del círculo del usuario supervisado; null si no es respaldo suyo. */
    fun vinculoDe(respaldos: List<RespaldoItem>, tutorCelular: String): String? =
        respaldos.firstOrNull { it.celular == tutorCelular }?.vinculoId

    fun usesFake(baseUrl: String = BuildConfig.PAY_BASE_URL): Boolean =
        baseUrl.isBlank() || baseUrl.equals("fake", ignoreCase = true)

    val api: PaymentsApi by lazy {
        if (usesFake()) FakePaymentsApi() else HttpPaymentsApi(BuildConfig.PAY_BASE_URL)
    }
}
