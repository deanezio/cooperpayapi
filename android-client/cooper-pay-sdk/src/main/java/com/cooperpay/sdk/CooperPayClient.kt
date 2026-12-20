package com.cooperpay.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class CooperPayClient(val config: CooperPayConfig) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private suspend fun <T> request(
        method: String,
        path: String,
        dataSerializer: KSerializer<T>,
        bodyJson: String? = null,
        usePublicKey: Boolean = false,
        useSecretKey: Boolean = false,
        useAdminKey: Boolean = false,
    ): CooperPayEnvelope<T> = withContext(Dispatchers.IO) {
        val fullUrl = "${config.baseUrl.trimEnd('/')}$path"
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-api-version", "1")
            if (usePublicKey) setRequestProperty("public-key", config.publicKey)
            if (useSecretKey) setRequestProperty("secret-key", config.secretKey)
            if (useAdminKey) setRequestProperty("x-admin-api-key", config.adminApiKey)
            if (bodyJson != null) {
                doOutput = true
                outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            }
        }

        val statusCode = conn.responseCode
        val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
        val rawBody = stream?.use { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()

        val envelope = runCatching {
            json.decodeFromString(CooperPayEnvelope.serializer(dataSerializer), rawBody)
        }.getOrElse {
            throw IllegalStateException("Gateway error (HTTP $statusCode): ${rawBody.take(240)}")
        }

        if (statusCode !in 200..299) {
            val detail = envelope.errors.joinToString(" | ") { "${it.field}: ${it.message}" }
            throw IllegalStateException(detail.ifBlank { envelope.message.ifBlank { "HTTP $statusCode" } })
        }
        envelope
    }

    // ==================== COLLECTIONS & PRN ====================

    suspend fun initializeMobileMoney(
        amount: Double,
        providerCode: String,
        msisdn: String,
        customerName: String,
        customerEmail: String,
        description: String,
        chargeCustomer: Boolean,
    ): CollectionAck {
        val body = buildJsonObject {
            put("merchant_reference", "auto")
            put("transaction_method", "MOBILE_MONEY")
            put("currency", "ZMW")
            put("amount", amount)
            put("provider_code", providerCode)
            put("msisdn", msisdn)
            put("customer_name", customerName)
            put("customer_email", customerEmail)
            put("description", description)
            put("charge_customer", chargeCustomer)
            put("require_confirmation", true)
        }.toString()
        return request("POST", "/v1/collections/initialize", CollectionAck.serializer(), body, usePublicKey = true).data!!
    }

    suspend fun confirmCollection(internalReference: String): CollectionAck {
        val body = buildJsonObject { put("internal_reference", internalReference) }.toString()
        return request("POST", "/v1/collections/confirm", CollectionAck.serializer(), body, usePublicKey = true).data!!
    }

    suspend fun lookupPrn(prn: String): PrnLookupResult {
        val enc = URLEncoder.encode(prn.trim(), "UTF-8")
        return request("GET", "/data/prn/$enc", PrnLookupResult.serializer(), usePublicKey = true).data!!
    }

    suspend fun collectForPaymentPrn(
        prn: String,
        amount: Double,
        providerCode: String,
        msisdn: String,
        customerName: String,
    ): CollectionAck {
        val body = buildJsonObject {
            put("prn", prn)
            put("merchant_reference", "auto")
            put("transaction_method", "MOBILE_MONEY")
            put("currency", "ZMW")
            put("amount", amount)
            put("provider_code", providerCode)
            put("msisdn", msisdn)
            put("customer_name", customerName)
            put("description", "ZRA PRN Settlement ($prn)")
            put("require_confirmation", false)
        }.toString()
        return request("POST", "/v1/collections/collect-for-payment", CollectionAck.serializer(), body, usePublicKey = true).data!!
    }

    suspend fun getCollection(reference: String): CollectionRecord {
        val enc = URLEncoder.encode(reference, "UTF-8")
        return request("GET", "/collections/$enc", CollectionRecord.serializer(), usePublicKey = true, useSecretKey = true).data!!
    }

    suspend fun listCollections(limit: Int = 40): List<CollectionRecord> =
        request("GET", "/collections?limit=$limit", ListSerializer(CollectionRecord.serializer()), usePublicKey = true, useSecretKey = true).data
            ?: emptyList()

    // ==================== PAYMENT INTENTS & REFUNDS ====================

    suspend fun createPaymentIntent(
        amountMinor: Long,
        currency: String,
        description: String,
        customerName: String,
        customerEmail: String,
    ): PaymentIntentRecord {
        val body = buildJsonObject {
            put("amountMinor", amountMinor)
            put("currency", currency)
            put("captureMethod", "AUTOMATIC")
            put("description", description)
            put("customerName", customerName)
            put("customerEmail", customerEmail)
        }.toString()
        return request("POST", "/api/payments/intents", PaymentIntentRecord.serializer(), body, usePublicKey = true, useSecretKey = true).data!!
    }

    suspend fun confirmPaymentIntent(
        intentId: String,
        clientSecret: String,
        paymentMethodJson: JsonObject,
    ): PaymentIntentRecord {
        val body = buildJsonObject {
            put("clientSecret", clientSecret)
            put("paymentMethod", paymentMethodJson)
        }.toString()
        return request("POST", "/api/payments/intents/$intentId/confirm", PaymentIntentRecord.serializer(), body, usePublicKey = true).data!!
    }

    suspend fun completePaymentAction(
        intentId: String,
        clientSecret: String,
        challengeId: String,
        otpOrPin: String?,
    ): PaymentIntentRecord {
        val body = buildJsonObject {
            put("clientSecret", clientSecret)
            put("challengeId", challengeId)
            if (!otpOrPin.isNullOrBlank()) put("otpOrPin", otpOrPin)
            put("approved", true)
        }.toString()
        return request("POST", "/api/payments/intents/$intentId/complete-action", PaymentIntentRecord.serializer(), body, usePublicKey = true).data!!
    }

    suspend fun listTransactions(): TransactionLedger =
        request("GET", "/api/payments/transactions", TransactionLedger.serializer(), usePublicKey = true, useSecretKey = true).data
            ?: TransactionLedger()

    suspend fun capturePaymentIntent(intentId: String): PaymentIntentRecord =
        request("POST", "/api/payments/intents/$intentId/capture", PaymentIntentRecord.serializer(), "{}", usePublicKey = true, useSecretKey = true).data!!

    suspend fun createRefund(paymentIntentId: String, notes: String? = null): RefundRecord {
        val body = buildJsonObject {
            put("paymentIntentId", paymentIntentId)
            put("reason", "REQUESTED_BY_CUSTOMER")
            if (!notes.isNullOrBlank()) put("notes", notes)
        }.toString()
        return request("POST", "/api/payments/refunds", RefundRecord.serializer(), body, usePublicKey = true, useSecretKey = true).data!!
    }

    // ==================== WALLETS ====================

    suspend fun getWalletBalances(): List<MerchantWallet> =
        request("GET", "/data/wallet-balances", WalletBalancesPayload.serializer(), usePublicKey = true, useSecretKey = true)
            .data?.merchantWallets ?: emptyList()

    suspend fun transferWalletFunds(
        currency: String,
        sourceWallet: String,
        destWallet: String,
        amountMinor: Long,
        reference: String,
    ): String {
        val body = buildJsonObject {
            put("currency", currency)
            put("source_wallet_type", sourceWallet)
            put("destination_wallet_type", destWallet)
            put("amount_minor", amountMinor)
            put("reference", reference)
        }.toString()
        return request("POST", "/data/wallet-transfers", JsonObject.serializer(), body, usePublicKey = true, useSecretKey = true).message
    }

    // ==================== MERCHANTS & ADD MERCHANT ====================

    suspend fun listMerchants(search: String = ""): List<MerchantSummary> {
        val q = if (search.isNotBlank()) "?search=${URLEncoder.encode(search.trim(), "UTF-8")}" else ""
        return request("GET", "/api/merchants$q", ListSerializer(MerchantSummary.serializer())).data ?: emptyList()
    }

    suspend fun getMerchant(merchantId: String): MerchantProfile =
        request("GET", "/api/merchants/$merchantId", MerchantProfile.serializer()).data!!

    suspend fun registerMerchant(payload: RegisterMerchantPayload): MerchantProfile {
        val body = json.encodeToString(RegisterMerchantPayload.serializer(), payload)
        return request("POST", "/api/merchants/register", MerchantProfile.serializer(), body).data!!
    }

    suspend fun approveMerchantSandbox(merchantId: String): String {
        val body = buildJsonObject {
            put("reviewerName", "Cooper Pay Android Admin")
            put("decision", "SANDBOX_APPROVED")
            put("notes", "Approved from Cooper Pay Android app")
        }.toString()
        return request("POST", "/api/compliance/merchants/$merchantId/review", JsonObject.serializer(), body, useAdminKey = true).message
    }

    suspend fun generateNewKeys(merchantId: String, accountId: String): ProvisionedKeys {
        val body = buildJsonObject { put("environment", "SANDBOX") }.toString()
        return request(
            "POST",
            "/api/merchants/$merchantId/accounts/$accountId/credentials/generate-new-keys",
            ProvisionedKeys.serializer(),
            body,
        ).data!!
    }

    // ==================== ZRA SMART INVOICE ====================

    suspend fun getZraDevice(): ZraDeviceStatus =
        request("GET", "/api/zra/device", ZraDeviceStatus.serializer(), usePublicKey = true, useSecretKey = true).data!!

    suspend fun listZraInvoices(limit: Int = 40): List<ZraInvoiceRecord> =
        request("GET", "/api/zra/invoices?limit=$limit", ListSerializer(ZraInvoiceRecord.serializer()), usePublicKey = true, useSecretKey = true).data
            ?: emptyList()

    suspend fun retryPendingZra(): String =
        request("POST", "/api/zra/invoices/retry-pending", JsonObject.serializer(), "{}", usePublicKey = true, useSecretKey = true).message
}
