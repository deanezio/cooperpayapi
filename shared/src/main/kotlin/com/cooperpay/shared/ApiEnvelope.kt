package com.cooperpay.shared

import kotlinx.serialization.Serializable

@Serializable
data class CooperPayApiResponse<T>(
    val status: String,
    val httpStatus: Int = 200,
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val requestId: String,
    val timestamp: String,
    val data: T? = null,
    val errors: List<FieldError> = emptyList(),
)

@Serializable
data class FieldError(
    val field: String,
    val code: String,
    val message: String,
)

@Serializable
data class HealthStatusResponse(
    val service: String,
    val environment: EnvironmentMode,
    val apiVersion: String,
    val databaseEngine: String,
    val databaseConnected: Boolean,
    val maintenanceMode: Boolean = false,
    val complianceEmail: String,
    val supportEmail: String = CooperPayConstants.SUPPORT_EMAIL,
)
