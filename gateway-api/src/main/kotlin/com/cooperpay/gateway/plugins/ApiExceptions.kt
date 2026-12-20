package com.cooperpay.gateway.plugins

import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.FieldError
import io.ktor.http.HttpStatusCode

class CooperPayApiException(
    val errorCode: CooperPayErrorCode,
    override val message: String = errorCode.summary,
    val fieldErrors: List<FieldError> = emptyList(),
    val httpStatus: HttpStatusCode = HttpStatusCode.fromValue(errorCode.httpStatus),
    val retryable: Boolean = errorCode.retryable,
    val retryAfterSeconds: Int? = null,
) : RuntimeException(message) {

    companion object {
        fun badRequest(
            message: String,
            fieldErrors: List<FieldError> = emptyList(),
            errorCode: CooperPayErrorCode = CooperPayErrorCode.MALFORMED_REQUEST,
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.BadRequest,
        )

        fun missingParameters(
            message: String = "One or more required parameters are missing.",
            fieldErrors: List<FieldError>,
        ): CooperPayApiException = CooperPayApiException(
            errorCode = CooperPayErrorCode.MISSING_REQUIRED_PARAMETERS,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.BadRequest,
        )

        fun unauthorized(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.INVALID_CREDENTIALS,
            message: String = errorCode.summary,
            fieldErrors: List<FieldError> = emptyList(),
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.Unauthorized,
        )

        fun forbidden(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.FORBIDDEN,
            message: String = errorCode.summary,
            fieldErrors: List<FieldError> = emptyList(),
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.Forbidden,
        )

        fun notFound(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
            message: String = errorCode.summary,
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            httpStatus = HttpStatusCode.NotFound,
        )

        fun conflict(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.DUPLICATE_ZRA_TPIN,
            message: String = errorCode.summary,
            fieldErrors: List<FieldError> = emptyList(),
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.Conflict,
        )

        fun unprocessableEntity(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
            message: String = errorCode.summary,
            fieldErrors: List<FieldError> = emptyList(),
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            fieldErrors = fieldErrors,
            httpStatus = HttpStatusCode.UnprocessableEntity,
        )

        fun internalError(
            message: String = CooperPayErrorCode.INTERNAL_SERVER_ERROR.summary,
        ): CooperPayApiException = CooperPayApiException(
            errorCode = CooperPayErrorCode.INTERNAL_SERVER_ERROR,
            message = message,
            httpStatus = HttpStatusCode.InternalServerError,
            retryable = true,
        )

        fun serviceUnavailable(
            errorCode: CooperPayErrorCode = CooperPayErrorCode.SERVICE_UNAVAILABLE,
            message: String = errorCode.summary,
            retryAfterSeconds: Int = 60,
        ): CooperPayApiException = CooperPayApiException(
            errorCode = errorCode,
            message = message,
            httpStatus = HttpStatusCode.ServiceUnavailable,
            retryable = true,
            retryAfterSeconds = retryAfterSeconds,
        )
    }
}
