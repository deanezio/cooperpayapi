package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.EnvironmentMode
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrontendEndpointsTest {

    private fun testConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_frontend_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun rootPathRedirectsToDashboard() = testApplication {
        application { cooperPayModule(testConfig()) }

        val noRedirectClient = createClient { followRedirects = false }
        val response = noRedirectClient.get("/")
        assertEquals(HttpStatusCode.Found, response.status)
        assertEquals("/dashboard", response.headers["Location"])
    }

    @Test
    fun dashboardServesAddMerchantWalletsTransactionsAndZraSections() = testApplication {
        application { cooperPayModule(testConfig()) }

        val response = client.get("/dashboard")
        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("Add New Merchant Business"))
        assertTrue(html.contains("Wallets &amp; Balances"))
        assertTrue(html.contains("Transactions &amp; Refunds"))
        assertTrue(html.contains("ZRA Smart Invoice"))
        assertTrue(html.contains("Webhooks &amp; Signed Callbacks"))
        assertTrue(html.contains(CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY))
    }

    @Test
    fun hostedCustomerCheckoutPayRouteServesAllPaymentRails() = testApplication {
        application { cooperPayModule(testConfig()) }

        val response = client.get("/pay")
        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("Cooper Pay — Secure Customer Checkout"))
        assertTrue(html.contains("Mobile Money"))
        assertTrue(html.contains("Visa / Card"))
        assertTrue(html.contains("ZRA PRN"))
        assertTrue(html.contains("NFS / Wallet"))
        assertTrue(html.contains("ZRA Smart Invoice Fiscal Receipt"))
    }
}
