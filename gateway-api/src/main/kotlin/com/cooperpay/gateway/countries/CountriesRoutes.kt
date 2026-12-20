package com.cooperpay.gateway.countries

import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.SupportedCountriesRegistry
import io.ktor.server.application.Application
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureCountriesRoutes() {
    routing {
        route("/api/countries") {
            get {
                call.respondSuccess(
                    data = SupportedCountriesRegistry.allCountries,
                    message = "Cooper Pay supported countries, transaction methods, transaction types, and currencies retrieved.",
                    code = "SUPPORTED_COUNTRIES_RETRIEVED",
                )
            }

            get("/{countryCode}") {
                val code = call.parameters["countryCode"].orEmpty()
                val country = SupportedCountriesRegistry.findByCode(code)
                    ?: throw CooperPayApiException.notFound(
                        errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                        message = "Country '$code' is not currently supported on Cooper Pay. Supported countries: ${SupportedCountriesRegistry.allCountries.joinToString(", ") { "${it.code} (${it.name})" }}.",
                    )

                call.respondSuccess(
                    data = country,
                    message = "Supported payment rails for ${country.name} (${country.code}) retrieved.",
                    code = "COUNTRY_DETAILS_RETRIEVED",
                )
            }
        }
    }
}
