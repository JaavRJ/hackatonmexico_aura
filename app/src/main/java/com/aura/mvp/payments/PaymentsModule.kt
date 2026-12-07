package com.aura.mvp.payments

import com.aura.mvp.BuildConfig
import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.ui.HttpPaymentsApi

/** Construcción de los clientes de pagos. Con `pay.baseUrl` vacío o "fake" se usa [FakePaymentsApi] (sin backend). */
object PaymentsModule {
    /** Usuario de la demo; el contrato identifica al usuario por nombre. */
    const val USUARIO = "laura"

    fun usesFake(baseUrl: String = BuildConfig.PAY_BASE_URL): Boolean =
        baseUrl.isBlank() || baseUrl.equals("fake", ignoreCase = true)

    val api: PaymentsApi by lazy {
        if (usesFake()) FakePaymentsApi() else HttpPaymentsApi(BuildConfig.PAY_BASE_URL)
    }
}
