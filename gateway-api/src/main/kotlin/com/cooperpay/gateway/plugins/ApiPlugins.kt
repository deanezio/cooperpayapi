package com.cooperpay.gateway.plugins

import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.FieldError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

val CooperPayJson = Json {
    prettyPrint = true
    isLenient = false
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

fun ApplicationCall.requestIdOrNew(): String = callId ?: UUID.randomUUID().toString()

suspend inline fun <reified T> ApplicationCall.respondSuccess(
    data: T,
    message: String = "Request processed successfully.",
    code: String = "OK",
    httpStatus: HttpStatusCode = HttpStatusCode.OK,
) {
    respond(
        status = httpStatus,
        message = CooperPayApiResponse(
            status = "SUCCESS",
            httpStatus = httpStatus.value,
            code = code,
            message = message,
            retryable = false,
            requestId = requestIdOrNew(),
            timestamp = Instant.now().toString(),
            data = data,
        ),
    )
}

/**
 * Standard 202 Accepted response for asynchronous Cooper Pay workflows
 * (mobile money prompts, card processing, payouts, and ZRA Smart Invoice submission).
 */
suspend inline fun <reified T> ApplicationCall.respondAccepted(
    data: T,
    message: String = "Request accepted and acknowledged. Cooper Pay will process it asynchronously and notify you via callback.",
    code: String = "ACCEPTED",
) {
    respond(
        status = HttpStatusCode.Accepted,
        message = CooperPayApiResponse(
            status = "ACCEPTED",
            httpStatus = HttpStatusCode.Accepted.value,
            code = code,
            message = message,
            retryable = false,
            requestId = requestIdOrNew(),
            timestamp = Instant.now().toString(),
            data = data,
        ),
    )
}

suspend fun ApplicationCall.respondError(
    httpStatus: HttpStatusCode,
    code: String,
    message: String,
    retryable: Boolean = httpStatus.value >= 500,
    retryAfterSeconds: Int? = null,
    errors: List<FieldError> = emptyList(),
) {
    if (retryAfterSeconds != null && retryAfterSeconds > 0) {
        response.header(HttpHeaders.RetryAfter, retryAfterSeconds.toString())
    }
    respond(
        status = httpStatus,
        message = CooperPayApiResponse<Unit>(
            status = "ERROR",
            httpStatus = httpStatus.value,
            code = code,
            message = message,
            retryable = retryable,
            requestId = requestIdOrNew(),
            timestamp = Instant.now().toString(),
            data = null,
            errors = errors,
        ),
    )
}

class MaintenancePluginConfig {
    lateinit var maintenanceState: MaintenanceState
}

val MaintenanceModePlugin = createApplicationPlugin(
    name = "CooperPayMaintenanceModePlugin",
    createConfiguration = ::MaintenancePluginConfig,
) {
    val state = pluginConfig.maintenanceState
    onCall { call ->
        val path = call.request.path()
        if (!path.startsWith("/api/") || path.startsWith("/api/admin/maintenance")) {
            return@onCall
        }

        val current = state.current()
        if (current.enabled) {
            call.respondError(
                httpStatus = HttpStatusCode.ServiceUnavailable,
                code = CooperPayErrorCode.MAINTENANCE_MODE.name,
                message = current.message,
                retryable = true,
                retryAfterSeconds = current.retryAfterSeconds,
            )
            return@onCall
        }
    }
}

val ApiVersionEnforcementPlugin = createApplicationPlugin("CooperPayApiVersionPlugin") {
    onCall { call ->
        val path = call.request.path()
        if (!path.startsWith("/api/")) {
            return@onCall
        }

        val version = call.request.headers[CooperPayConstants.API_VERSION_HEADER]?.trim()
        if (version.isNullOrEmpty()) {
            call.respondError(
                httpStatus = HttpStatusCode.Unauthorized,
                code = CooperPayErrorCode.MISSING_REQUIRED_HEADER.name,
                message = "Unauthorized: mandatory header '${CooperPayConstants.API_VERSION_HEADER}' is missing. Accepted value: '${CooperPayConstants.CURRENT_API_VERSION}'.",
                retryable = false,
                errors = listOf(
                    FieldError(
                        field = CooperPayConstants.API_VERSION_HEADER,
                        code = "REQUIRED_HEADER",
                        message = "Provide header ${CooperPayConstants.API_VERSION_HEADER}: ${CooperPayConstants.CURRENT_API_VERSION}",
                    ),
                ),
            )
            return@onCall
        }

        if (version !in CooperPayConstants.SUPPORTED_API_VERSIONS) {
            call.respondError(
                httpStatus = HttpStatusCode.UnprocessableEntity,
                code = CooperPayErrorCode.UNSUPPORTED_API_VERSION.name,
                message = "Unsupported API version '$version'. Supported versions: ${CooperPayConstants.SUPPORTED_API_VERSIONS.joinToString(", ")}.",
                retryable = false,
                errors = listOf(
                    FieldError(
                        field = CooperPayConstants.API_VERSION_HEADER,
                        code = "UNSUPPORTED_VERSION",
                        message = "Supported values: ${CooperPayConstants.SUPPORTED_API_VERSIONS.joinToString(", ")}",
                    ),
                ),
            )
            return@onCall
        }

        call.response.header(CooperPayConstants.API_VERSION_HEADER, version)
    }
}

@OptIn(ExperimentalSerializationApi::class)
private fun findMissingFieldException(throwable: Throwable?): MissingFieldException? {
    var current = throwable
    while (current != null) {
        if (current is MissingFieldException) return current
        current = current.cause
    }
    return null
}

private fun findCause(throwable: Throwable?, predicate: (Throwable) -> Boolean): Throwable? {
    var current = throwable
    while (current != null) {
        if (predicate(current)) return current
        current = current.cause
    }
    return null
}

@OptIn(ExperimentalSerializationApi::class)
fun Application.configurePlugins(maintenanceState: MaintenanceState) {
    install(CallId) {
        header(CooperPayConstants.REQUEST_ID_HEADER)
        generate { UUID.randomUUID().toString() }
        verify { it.isNotBlank() && it.length <= 128 }
        replyToHeader(CooperPayConstants.REQUEST_ID_HEADER)
    }

    install(CallLogging) {
        level = Level.INFO
    }

    install(CORS) {
        anyHost()
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader(CooperPayConstants.API_VERSION_HEADER)
        allowHeader(CooperPayConstants.PUBLIC_KEY_HEADER)
        allowHeader(CooperPayConstants.SECRET_KEY_HEADER)
        allowHeader(CooperPayConstants.IDEMPOTENCY_KEY_HEADER)
        allowHeader(CooperPayConstants.ADMIN_API_KEY_HEADER)
        allowHeader(CooperPayConstants.REQUEST_ID_HEADER)
        exposeHeader(CooperPayConstants.IDEMPOTENT_REPLAYED_HEADER)
        exposeHeader(CooperPayConstants.REQUEST_ID_HEADER)
    }

    install(ContentNegotiation) {
        json(CooperPayJson)
    }

    install(StatusPages) {
        exception<CooperPayApiException> { call, cause ->
            call.respondError(
                httpStatus = cause.httpStatus,
                code = cause.errorCode.name,
                message = cause.message,
                retryable = cause.retryable,
                retryAfterSeconds = cause.retryAfterSeconds,
                errors = cause.fieldErrors,
            )
        }

        exception<BadRequestException> { call, cause ->
            val missing = findMissingFieldException(cause)
            if (missing != null) {
                call.respondError(
                    httpStatus = HttpStatusCode.BadRequest,
                    code = CooperPayErrorCode.MISSING_REQUIRED_PARAMETERS.name,
                    message = "Missing required request parameter(s): ${missing.missingFields.joinToString(", ")}.",
                    retryable = false,
                    errors = missing.missingFields.map { fieldName ->
                        FieldError(
                            field = fieldName,
                            code = "REQUIRED",
                            message = "Field '$fieldName' is required.",
                        )
                    },
                )
            } else {
                val serializationErr = findCause(cause) { it is SerializationException }
                call.respondError(
                    httpStatus = HttpStatusCode.BadRequest,
                    code = CooperPayErrorCode.MALFORMED_REQUEST.name,
                    message = serializationErr?.message ?: cause.cause?.message ?: "Malformed JSON request payload.",
                    retryable = false,
                )
            }
        }

        exception<ContentTransformationException> { call, cause ->
            val missing = findMissingFieldException(cause)
            if (missing != null) {
                call.respondError(
                    httpStatus = HttpStatusCode.BadRequest,
                    code = CooperPayErrorCode.MISSING_REQUIRED_PARAMETERS.name,
                    message = "Missing required request parameter(s): ${missing.missingFields.joinToString(", ")}.",
                    retryable = false,
                    errors = missing.missingFields.map { fieldName ->
                        FieldError(
                            field = fieldName,
                            code = "REQUIRED",
                            message = "Field '$fieldName' is required.",
                        )
                    },
                )
            } else {
                call.respondError(
                    httpStatus = HttpStatusCode.BadRequest,
                    code = CooperPayErrorCode.MALFORMED_REQUEST.name,
                    message = cause.message ?: "Unable to parse request payload.",
                    retryable = false,
                )
            }
        }

        exception<SQLException> { call, cause ->
            call.application.environment.log.error("Database failure while handling Cooper Pay request", cause)
            call.respondError(
                httpStatus = HttpStatusCode.ServiceUnavailable,
                code = CooperPayErrorCode.DATABASE_UNAVAILABLE.name,
                message = CooperPayErrorCode.DATABASE_UNAVAILABLE.summary,
                retryable = true,
                retryAfterSeconds = 30,
            )
        }

        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled Cooper Pay gateway exception", cause)
            call.respondError(
                httpStatus = HttpStatusCode.InternalServerError,
                code = CooperPayErrorCode.INTERNAL_SERVER_ERROR.name,
                message = "Internal Server Error: we had a glitch on our servers. Retry shortly or contact ${CooperPayConstants.SUPPORT_EMAIL} with requestId '${call.requestIdOrNew()}'.",
                retryable = true,
            )
        }

        status(HttpStatusCode.NotFound) { call, _ ->
            call.respondError(
                httpStatus = HttpStatusCode.NotFound,
                code = CooperPayErrorCode.ENDPOINT_NOT_FOUND.name,
                message = "Resource or endpoint '${call.request.path()}' does not exist on Cooper Pay.",
                retryable = false,
            )
        }

        status(HttpStatusCode.MethodNotAllowed) { call, _ ->
            call.respondError(
                httpStatus = HttpStatusCode.MethodNotAllowed,
                code = CooperPayErrorCode.METHOD_NOT_ALLOWED.name,
                message = "HTTP method '${call.request.local.method.value}' is not allowed on '${call.request.path()}'.",
                retryable = false,
            )
        }

        status(HttpStatusCode.UnsupportedMediaType) { call, _ ->
            call.respondError(
                httpStatus = HttpStatusCode.UnsupportedMediaType,
                code = CooperPayErrorCode.UNSUPPORTED_MEDIA_TYPE.name,
                message = "Unsupported Content-Type. Send requests with 'Content-Type: application/json'.",
                retryable = false,
            )
        }
    }

    install(MaintenanceModePlugin) {
        this.maintenanceState = maintenanceState
    }

    install(ApiVersionEnforcementPlugin)
}
