package com.cooperpay.gateway.plugins

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.shared.MaintenanceStatusDto
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

class MaintenanceState(config: GatewayConfig) {
    private val state = AtomicReference(
        MaintenanceStatusDto(
            enabled = config.maintenanceMode,
            message = config.maintenanceMessage,
            retryAfterSeconds = config.maintenanceRetryAfterSeconds,
            updatedAt = Instant.now().toString(),
        ),
    )

    fun current(): MaintenanceStatusDto = state.get()

    fun isEnabled(): Boolean = state.get().enabled

    fun update(
        enabled: Boolean,
        message: String? = null,
        retryAfterSeconds: Int? = null,
    ): MaintenanceStatusDto {
        return state.updateAndGet { prev ->
            MaintenanceStatusDto(
                enabled = enabled,
                message = message?.trim().takeUnless { it.isNullOrBlank() } ?: prev.message,
                retryAfterSeconds = retryAfterSeconds ?: prev.retryAfterSeconds,
                updatedAt = Instant.now().toString(),
            )
        }
    }
}
