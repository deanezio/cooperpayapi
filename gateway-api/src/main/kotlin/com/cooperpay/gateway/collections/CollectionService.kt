package com.cooperpay.gateway.collections

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.security.GatewayRsaKeyManager
import com.cooperpay.gateway.wallets.WalletRepository
import com.cooperpay.gateway.zra.ZraSmartInvoiceService
import com.cooperpay.shared.CallbackDispatchLogDto
import com.cooperpay.shared.CollectForPaymentRequest
import com.cooperpay.shared.CollectionAckResponse
import com.cooperpay.shared.CollectionStatus
import com.cooperpay.shared.CollectionTransactionDto
import com.cooperpay.shared.ConfirmCollectionRequest
import com.cooperpay.shared.CooperPayCallbackPayload
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayPaymentOptionsCatalog
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.HostedCardCheckoutSubmitRequest
import com.cooperpay.shared.InitializeCollectionRequest
import com.cooperpay.shared.PaymentProviderOptionDto
import com.cooperpay.shared.PrnLookupResponse
import com.cooperpay.shared.PrnValidationStatus
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import com.cooperpay.shared.ZambiaValidators
import com.cooperpay.shared.ZraFiscalReceiptDto
import com.cooperpay.shared.ZraPaymentTypeCode
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.Instant

data class HostedCheckoutCompletionResult(
    val collection: CollectionTransactionDto,
    val signedRedirectUrl: String?,
)

class CollectionService(
    private val repository: CollectionRepository,
    private val walletRepository: WalletRepository,
    private val callbackDispatcher: CallbackDispatcher,
    private val rsaKeyManager: GatewayRsaKeyManager,
    private val zraSmartInvoiceService: ZraSmartInvoiceService? = null,
) {
    private val random = SecureRandom()
    private val refAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    // ========================================================================
    // Step 1: Initialize Collection (2-step default, or 1-step if require_confirmation=false)
    // ========================================================================

    suspend fun initializeCollection(
        context: AuthenticatedMerchantContext,
        request: InitializeCollectionRequest,
        baseOrigin: String,
    ): CollectionAckResponse {
        val validated = validateCollectionInputs(
            context = context,
            transactionMethodRaw = request.transactionMethod,
            currencyRaw = request.currency,
            amount = request.amount,
            providerCodeRaw = request.providerCode,
            msisdnRaw = request.msisdn,
            redirectUrlRaw = request.redirectUrl,
            merchantReferenceRaw = request.merchantReference,
            customerEmail = request.customerEmail,
            isServicePayment = false,
        )

        val now = Instant.now().toString()
        val internalRef = "COOPAY${randomRef(14)}"
        val fees = computeFees(
            requestAmountMinor = validated.amountMinor,
            method = validated.method,
            chargeCustomer = request.chargeCustomer,
            isServicePayment = false,
        )

        val initialDto = CollectionTransactionDto(
            id = 0L,
            merchantReference = validated.merchantReference,
            internalReference = internalRef,
            transactionType = "COLLECTION",
            transactionMethod = validated.method,
            requestCurrency = validated.currency,
            requestAmount = validated.amountMinor / 100.0,
            transactionCurrency = validated.currency,
            transactionAmount = fees.transactionAmountMinor / 100.0,
            transactionCharge = fees.chargeMinor / 100.0,
            chargeCustomer = request.chargeCustomer,
            totalCredit = fees.totalCreditMinor / 100.0,
            providerCode = validated.provider.providerCode,
            institutionName = validated.provider.providerName,
            transactionAccount = validated.normalizedMsisdn,
            customerName = request.customerName?.trim()?.takeIf { it.isNotEmpty() },
            customerEmail = request.customerEmail?.trim()?.takeIf { it.isNotEmpty() },
            description = request.description?.trim()?.takeIf { it.isNotEmpty() },
            redirectUrl = validated.redirectUrl,
            paymentUrl = null,
            prn = null,
            prnStatus = null,
            transactionStatus = CollectionStatus.PENDING,
            statusMessage = "Collection initialized successfully. Confirm charges",
            createdAt = now,
            updatedAt = now,
        )

        val stored = repository.insertCollection(
            StoredCollectionRow(
                dto = initialDto,
                merchantId = context.merchantId,
                accountId = context.accountId,
                environment = context.environment,
                requestAmountMinor = validated.amountMinor,
                transactionAmountMinor = fees.transactionAmountMinor,
                transactionChargeMinor = fees.chargeMinor,
                totalCreditMinor = fees.totalCreditMinor,
            ),
        )

        val accountCallbacks = repository.getAccountCallbackSettings(context.accountId)
        val callbackUrl = accountCallbacks?.callbackUrl ?: "https://merchant.demo.cooperpay.co.zm/webhooks/collections"

        return if (request.requireConfirmation) {
            // Step 1 of 2-step flow: dispatch `transaction.charges` callback so merchant sees exact fees
            callbackDispatcher.dispatchCallback(
                merchantId = context.merchantId,
                accountId = context.accountId,
                signingKey = context.signingKey,
                targetUrl = callbackUrl,
                event = "transaction.charges",
                payload = toCollectionCallbackPayload(stored.dto),
            )
            CollectionAckResponse(
                internalReference = stored.dto.internalReference,
                merchantReference = stored.dto.merchantReference,
                transactionStatus = stored.dto.transactionStatus,
                requestAmount = stored.dto.requestAmount,
                transactionCharge = stored.dto.transactionCharge,
                transactionAmount = stored.dto.transactionAmount,
                totalCredit = stored.dto.totalCredit,
                chargeCustomer = stored.dto.chargeCustomer,
            )
        } else {
            // Single-step flow: immediately confirm and execute
            executeConfirmation(stored, context.signingKey, callbackUrl, accountCallbacks, baseOrigin)
        }
    }

    // ========================================================================
    // Step 2: Confirm Collection (`POST /collections/confirm`)
    // ========================================================================

    suspend fun confirmCollection(
        context: AuthenticatedMerchantContext,
        request: ConfirmCollectionRequest,
        baseOrigin: String,
    ): CollectionAckResponse {
        val ref = request.internalReference.trim()
        if (ref.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "internal_reference should not be empty",
                fieldErrors = listOf(FieldError("internal_reference", "REQUIRED", "internal_reference is required.")),
            )
        }

        val stored = repository.findByReferenceForAccount(context.accountId, ref)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.COLLECTION_NOT_FOUND,
                message = "No collection found for internal_reference '$ref'.",
            )

        if (stored.dto.transactionStatus != CollectionStatus.PENDING) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Collection '${stored.dto.internalReference}' cannot be confirmed in status '${stored.dto.transactionStatus}'.",
            )
        }

        val accountCallbacks = repository.getAccountCallbackSettings(context.accountId)
        val callbackUrl = accountCallbacks?.callbackUrl ?: "https://merchant.demo.cooperpay.co.zm/webhooks/collections"
        return executeConfirmation(stored, context.signingKey, callbackUrl, accountCallbacks, baseOrigin)
    }

    // ========================================================================
    // Collect for Payment (ZRA / Government PRN Validation + Collection + Auto-Settlement)
    // ========================================================================

    suspend fun collectForPayment(
        context: AuthenticatedMerchantContext,
        request: CollectForPaymentRequest,
        baseOrigin: String,
    ): CollectionAckResponse {
        val rawPrn = request.prn.trim().uppercase()
        if (rawPrn.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "prn should not be empty",
                fieldErrors = listOf(FieldError("prn", "REQUIRED", "Payment Registration Number (prn) is required.")),
            )
        }

        val validated = validateCollectionInputs(
            context = context,
            transactionMethodRaw = request.transactionMethod,
            currencyRaw = request.currency,
            amount = request.amount,
            providerCodeRaw = request.providerCode,
            msisdnRaw = request.msisdn,
            redirectUrlRaw = request.redirectUrl,
            merchantReferenceRaw = request.merchantReference,
            customerEmail = request.customerEmail,
            isServicePayment = true,
        )

        val now = Instant.now().toString()
        val internalRef = "COOPAY${randomRef(14)}"
        val fees = computeFees(
            requestAmountMinor = validated.amountMinor,
            method = validated.method,
            chargeCustomer = request.chargeCustomer,
            isServicePayment = true,
        )

        val prnCheck = lookupPrn(rawPrn)
        val accountCallbacks = repository.getAccountCallbackSettings(context.accountId)
        val callbackUrl = accountCallbacks?.callbackUrl ?: "https://merchant.demo.cooperpay.co.zm/webhooks/collections"
        val serviceCallbackUrl = accountCallbacks?.servicePaymentNotificationsUrl
            ?: callbackUrl

        // Pre-Collection PRN Validation: if PRN is invalid, expired, or already paid,
        // do NOT pull customer funds — notify merchant immediately via service payment callback!
        if (!prnCheck.eligible) {
            val failedDto = CollectionTransactionDto(
                id = 0L,
                merchantReference = validated.merchantReference,
                internalReference = internalRef,
                transactionType = "SERVICE_PAYMENT",
                transactionMethod = validated.method,
                requestCurrency = validated.currency,
                requestAmount = validated.amountMinor / 100.0,
                transactionCurrency = validated.currency,
                transactionAmount = fees.transactionAmountMinor / 100.0,
                transactionCharge = fees.chargeMinor / 100.0,
                chargeCustomer = request.chargeCustomer,
                totalCredit = 0.0,
                providerCode = validated.provider.providerCode,
                institutionName = validated.provider.providerName,
                transactionAccount = validated.normalizedMsisdn,
                customerName = request.customerName?.trim()?.takeIf { it.isNotEmpty() },
                customerEmail = request.customerEmail?.trim()?.takeIf { it.isNotEmpty() },
                description = request.description?.trim()?.takeIf { it.isNotEmpty() } ?: "PRN Payment $rawPrn",
                redirectUrl = validated.redirectUrl,
                paymentUrl = null,
                prn = rawPrn,
                prnStatus = prnCheck.status,
                transactionStatus = CollectionStatus.FAILED,
                statusMessage = prnCheck.message,
                createdAt = now,
                updatedAt = now,
            )
            val storedFailed = repository.insertCollection(
                StoredCollectionRow(
                    dto = failedDto,
                    merchantId = context.merchantId,
                    accountId = context.accountId,
                    environment = context.environment,
                    requestAmountMinor = validated.amountMinor,
                    transactionAmountMinor = fees.transactionAmountMinor,
                    transactionChargeMinor = fees.chargeMinor,
                    totalCreditMinor = 0L,
                ),
            )

            callbackDispatcher.dispatchCallback(
                merchantId = context.merchantId,
                accountId = context.accountId,
                signingKey = context.signingKey,
                targetUrl = serviceCallbackUrl,
                event = "payment.failed",
                payload = toServicePaymentCallbackPayload(storedFailed.dto),
            )

            return CollectionAckResponse(
                internalReference = storedFailed.dto.internalReference,
                merchantReference = storedFailed.dto.merchantReference,
                transactionStatus = CollectionStatus.FAILED,
                requestAmount = storedFailed.dto.requestAmount,
                transactionCharge = storedFailed.dto.transactionCharge,
                transactionAmount = storedFailed.dto.transactionAmount,
                totalCredit = 0.0,
                chargeCustomer = request.chargeCustomer,
                prn = rawPrn,
                prnStatus = prnCheck.status,
            )
        }

        val initialDto = CollectionTransactionDto(
            id = 0L,
            merchantReference = validated.merchantReference,
            internalReference = internalRef,
            transactionType = "COLLECTION",
            transactionMethod = validated.method,
            requestCurrency = validated.currency,
            requestAmount = validated.amountMinor / 100.0,
            transactionCurrency = validated.currency,
            transactionAmount = fees.transactionAmountMinor / 100.0,
            transactionCharge = fees.chargeMinor / 100.0,
            chargeCustomer = request.chargeCustomer,
            totalCredit = fees.totalCreditMinor / 100.0,
            providerCode = validated.provider.providerCode,
            institutionName = validated.provider.providerName,
            transactionAccount = validated.normalizedMsisdn,
            customerName = request.customerName?.trim()?.takeIf { it.isNotEmpty() },
            customerEmail = request.customerEmail?.trim()?.takeIf { it.isNotEmpty() },
            description = request.description?.trim()?.takeIf { it.isNotEmpty() } ?: "Collect for PRN $rawPrn",
            redirectUrl = validated.redirectUrl,
            paymentUrl = null,
            prn = rawPrn,
            prnStatus = PrnValidationStatus.ELIGIBLE,
            transactionStatus = CollectionStatus.PENDING,
            statusMessage = "PRN validated. Collection initialized.",
            createdAt = now,
            updatedAt = now,
        )

        val stored = repository.insertCollection(
            StoredCollectionRow(
                dto = initialDto,
                merchantId = context.merchantId,
                accountId = context.accountId,
                environment = context.environment,
                requestAmountMinor = validated.amountMinor,
                transactionAmountMinor = fees.transactionAmountMinor,
                transactionChargeMinor = fees.chargeMinor,
                totalCreditMinor = fees.totalCreditMinor,
            ),
        )

        return if (request.requireConfirmation) {
            callbackDispatcher.dispatchCallback(
                merchantId = context.merchantId,
                accountId = context.accountId,
                signingKey = context.signingKey,
                targetUrl = callbackUrl,
                event = "transaction.charges",
                payload = toCollectionCallbackPayload(stored.dto),
            )
            CollectionAckResponse(
                internalReference = stored.dto.internalReference,
                merchantReference = stored.dto.merchantReference,
                transactionStatus = stored.dto.transactionStatus,
                requestAmount = stored.dto.requestAmount,
                transactionCharge = stored.dto.transactionCharge,
                transactionAmount = stored.dto.transactionAmount,
                totalCredit = stored.dto.totalCredit,
                chargeCustomer = stored.dto.chargeCustomer,
                prn = rawPrn,
                prnStatus = PrnValidationStatus.ELIGIBLE,
            )
        } else {
            executeConfirmation(stored, context.signingKey, callbackUrl, accountCallbacks, baseOrigin)
        }
    }

    // ========================================================================
    // Hosted Card Checkout Completion (`POST /complete-payment/{internalReference}`)
    // ========================================================================

    fun findForHostedCheckout(internalReference: String): CollectionTransactionDto? =
        repository.findByInternalReference(internalReference)?.dto

    suspend fun completeHostedCardCheckout(
        internalReference: String,
        submit: HostedCardCheckoutSubmitRequest,
    ): HostedCheckoutCompletionResult {
        val stored = repository.findByInternalReference(internalReference)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.COLLECTION_NOT_FOUND,
                message = "Hosted checkout session '$internalReference' was not found.",
            )

        val accountCallbacks = repository.getAccountCallbackSettings(stored.accountId)
        val signingKey = accountCallbacks?.signingKey.orEmpty()
        val callbackUrl = accountCallbacks?.callbackUrl ?: "https://merchant.demo.cooperpay.co.zm/webhooks/collections"
        val serviceCallbackUrl = accountCallbacks?.servicePaymentNotificationsUrl ?: callbackUrl

        if (stored.dto.transactionStatus != CollectionStatus.AWAITING_CARD_CHECKOUT) {
            return HostedCheckoutCompletionResult(
                collection = stored.dto,
                signedRedirectUrl = buildSignedRedirectUrl(stored.dto, signingKey),
            )
        }

        val now = Instant.now().toString()
        val action = submit.action.trim().uppercase()

        val updatedRow: StoredCollectionRow = when (action) {
            "APPROVE" -> {
                val receipt = fiscalizeCollectionSale(stored, accountCallbacks, now)
                val completedDto = stored.dto.copy(
                    transactionStatus = CollectionStatus.COMPLETED,
                    statusMessage = "Transaction Completed Successfully",
                    zraFiscalReceipt = receipt,
                    updatedAt = now,
                )
                val row = stored.copy(dto = completedDto)
                repository.updateCollection(row)

                // Credit MERCHANT_COLLECTION with 10% Card rolling reserve & release uncleared hold
                walletRepository.recordCapturedCollection(
                    merchantId = stored.merchantId,
                    accountId = stored.accountId,
                    currency = completedDto.transactionCurrency,
                    capturedAmountMinor = stored.totalCreditMinor,
                    applyCardRollingReserve = true,
                    releaseUnclearedMinor = stored.totalCreditMinor,
                )

                callbackDispatcher.dispatchCallback(
                    merchantId = stored.merchantId,
                    accountId = stored.accountId,
                    signingKey = signingKey,
                    targetUrl = callbackUrl,
                    event = "transaction.completed",
                    payload = toCollectionCallbackPayload(completedDto),
                )

                // If linked to a PRN, automatically settle the PRN & fire `payment.completed`
                if (!completedDto.prn.isNullOrBlank()) {
                    executePrnSettlement(row, signingKey, serviceCallbackUrl, now)
                }
                row
            }

            "CANCEL" -> {
                walletRepository.releaseAuthorizationHold(
                    accountId = stored.accountId,
                    currency = stored.dto.transactionCurrency,
                    amountMinor = stored.totalCreditMinor,
                )
                val cancelledDto = stored.dto.copy(
                    transactionStatus = CollectionStatus.CANCELLED,
                    statusMessage = "Customer cancelled the card checkout",
                    totalCredit = 0.0,
                    updatedAt = now,
                )
                val row = stored.copy(dto = cancelledDto, totalCreditMinor = 0L)
                repository.updateCollection(row)
                callbackDispatcher.dispatchCallback(
                    merchantId = stored.merchantId,
                    accountId = stored.accountId,
                    signingKey = signingKey,
                    targetUrl = callbackUrl,
                    event = "transaction.cancelled",
                    payload = toCollectionCallbackPayload(cancelledDto),
                )
                row
            }

            else -> {
                walletRepository.releaseAuthorizationHold(
                    accountId = stored.accountId,
                    currency = stored.dto.transactionCurrency,
                    amountMinor = stored.totalCreditMinor,
                )
                val failedDto = stored.dto.copy(
                    transactionStatus = CollectionStatus.FAILED,
                    statusMessage = "Card transaction declined by issuing bank",
                    totalCredit = 0.0,
                    updatedAt = now,
                )
                val row = stored.copy(dto = failedDto, totalCreditMinor = 0L)
                repository.updateCollection(row)
                callbackDispatcher.dispatchCallback(
                    merchantId = stored.merchantId,
                    accountId = stored.accountId,
                    signingKey = signingKey,
                    targetUrl = callbackUrl,
                    event = "transaction.failed",
                    payload = toCollectionCallbackPayload(failedDto),
                )
                row
            }
        }

        val refreshed = repository.findByInternalReference(internalReference)?.dto ?: updatedRow.dto
        return HostedCheckoutCompletionResult(
            collection = refreshed,
            signedRedirectUrl = buildSignedRedirectUrl(refreshed, signingKey),
        )
    }

    // ========================================================================
    // PRN Validation Helper & Collection / Callback Queries
    // ========================================================================

    fun lookupPrn(rawPrn: String): PrnLookupResponse {
        val prn = rawPrn.trim().uppercase()
        return when {
            prn.length < 8 || prn.startsWith("INV") -> PrnLookupResponse(
                prn = prn,
                status = PrnValidationStatus.INVALID,
                eligible = false,
                message = "PRN '$prn' is invalid or does not exist on ZRA/MDA registry.",
            )
            prn.startsWith("EXP") || prn.endsWith("999") -> PrnLookupResponse(
                prn = prn,
                status = PrnValidationStatus.EXPIRED,
                eligible = false,
                message = "PRN '$prn' has expired and is no longer eligible for payment.",
            )
            prn.startsWith("PAID") || repository.isPrnPaid(prn) -> PrnLookupResponse(
                prn = prn,
                status = PrnValidationStatus.ALREADY_PAID,
                eligible = false,
                message = "PRN '$prn' has already been paid.",
            )
            else -> PrnLookupResponse(
                prn = prn,
                status = PrnValidationStatus.ELIGIBLE,
                eligible = true,
                taxpayerName = "Cooper Pay Sandbox Taxpayer",
                currency = "ZMW",
                message = "PRN '$prn' is valid and eligible for payment.",
            )
        }
    }

    fun getCollection(context: AuthenticatedMerchantContext, reference: String): CollectionTransactionDto =
        repository.findByReferenceForAccount(context.accountId, reference.trim())?.dto
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.COLLECTION_NOT_FOUND,
                message = "Collection '$reference' was not found for account '${context.accountCode}'.",
            )

    fun listCollections(context: AuthenticatedMerchantContext, limit: Int = 50): List<CollectionTransactionDto> =
        repository.listForAccount(context.accountId, limit)

    fun listCallbackLogs(
        context: AuthenticatedMerchantContext,
        internalReference: String? = null,
        limit: Int = 50,
    ): List<CallbackDispatchLogDto> = repository.listCallbackLogs(context.accountId, internalReference, limit)

    // ========================================================================
    // Internal Execution & Validation Helpers
    // ========================================================================

    private suspend fun executeConfirmation(
        stored: StoredCollectionRow,
        signingKey: String,
        callbackUrl: String,
        accountCallbacks: MerchantAccountCallbackUrls?,
        baseOrigin: String,
    ): CollectionAckResponse {
        val now = Instant.now().toString()
        val d = stored.dto

        // Card Flow -> generate hosted payment_url and hold amount in uncleared_balance
        if (d.transactionMethod == TransactionMethod.BANK_CARD) {
            val paymentUrl = "${baseOrigin.trimEnd('/')}/complete-payment/${d.internalReference}"
            val updatedDto = d.copy(
                paymentUrl = paymentUrl,
                transactionStatus = CollectionStatus.AWAITING_CARD_CHECKOUT,
                statusMessage = "Redirect customer to payment_url to complete card checkout.",
                updatedAt = now,
            )
            repository.updateCollection(stored.copy(dto = updatedDto))
            walletRepository.recordAuthorizationHold(
                merchantId = stored.merchantId,
                accountId = stored.accountId,
                currency = updatedDto.transactionCurrency,
                amountMinor = stored.totalCreditMinor,
            )
            return CollectionAckResponse(
                internalReference = updatedDto.internalReference,
                merchantReference = updatedDto.merchantReference,
                paymentUrl = paymentUrl,
                transactionStatus = updatedDto.transactionStatus,
                requestAmount = updatedDto.requestAmount,
                transactionCharge = updatedDto.transactionCharge,
                transactionAmount = updatedDto.transactionAmount,
                totalCredit = updatedDto.totalCredit,
                chargeCustomer = updatedDto.chargeCustomer,
                prn = updatedDto.prn,
                prnStatus = updatedDto.prnStatus,
            )
        }

        // Mobile Money Flow -> evaluate deterministic sandbox MSISDN rules
        val msisdnDigits = d.transactionAccount.orEmpty().filter { it.isDigit() }
        val serviceCallbackUrl = accountCallbacks?.servicePaymentNotificationsUrl ?: callbackUrl

        val (finalStatus, statusMessage, eventName) = when {
            msisdnDigits.endsWith("0002") || msisdnDigits.endsWith("9999") ->
                Triple(CollectionStatus.FAILED, "Balance Insufficient for the transaction", "transaction.failed")
            msisdnDigits.endsWith("0000") ->
                Triple(CollectionStatus.CANCELLED, "Customer cancelled the Mobile Money prompt", "transaction.cancelled")
            else ->
                Triple(CollectionStatus.COMPLETED, "Transaction Completed Successfully", "transaction.completed")
        }

        val finalTotalCreditMinor = if (finalStatus == CollectionStatus.COMPLETED) stored.totalCreditMinor else 0L
        val receipt = if (finalStatus == CollectionStatus.COMPLETED) {
            fiscalizeCollectionSale(stored, accountCallbacks, now)
        } else {
            null
        }
        val finalDto = d.copy(
            transactionStatus = finalStatus,
            statusMessage = statusMessage,
            totalCredit = finalTotalCreditMinor / 100.0,
            zraFiscalReceipt = receipt,
            updatedAt = now,
        )
        val finalRow = stored.copy(dto = finalDto, totalCreditMinor = finalTotalCreditMinor)
        repository.updateCollection(finalRow)

        if (finalStatus == CollectionStatus.COMPLETED) {
            walletRepository.recordCapturedCollection(
                merchantId = stored.merchantId,
                accountId = stored.accountId,
                currency = finalDto.transactionCurrency,
                capturedAmountMinor = finalTotalCreditMinor,
                applyCardRollingReserve = false,
                releaseUnclearedMinor = 0L,
            )
        }

        callbackDispatcher.dispatchCallback(
            merchantId = stored.merchantId,
            accountId = stored.accountId,
            signingKey = signingKey,
            targetUrl = callbackUrl,
            event = eventName,
            payload = toCollectionCallbackPayload(finalDto),
        )

        // If Collect-for-Payment (PRN) succeeded, automatically settle PRN & emit `payment.completed`!
        if (finalStatus == CollectionStatus.COMPLETED && !finalDto.prn.isNullOrBlank()) {
            executePrnSettlement(finalRow, signingKey, serviceCallbackUrl, now)
        }

        return CollectionAckResponse(
            internalReference = finalDto.internalReference,
            merchantReference = finalDto.merchantReference,
            transactionStatus = finalDto.transactionStatus,
            requestAmount = finalDto.requestAmount,
            transactionCharge = finalDto.transactionCharge,
            transactionAmount = finalDto.transactionAmount,
            totalCredit = finalDto.totalCredit,
            chargeCustomer = finalDto.chargeCustomer,
            prn = finalDto.prn,
            prnStatus = finalDto.prnStatus,
        )
    }

    private suspend fun executePrnSettlement(
        row: StoredCollectionRow,
        signingKey: String,
        serviceCallbackUrl: String,
        paidAt: String,
    ) {
        val prn = row.dto.prn ?: return
        repository.markPrnPaid(
            prn = prn,
            merchantId = row.merchantId,
            accountId = row.accountId,
            internalReference = row.dto.internalReference,
            currency = row.dto.requestCurrency,
            amountMinor = row.requestAmountMinor,
            paidAt = paidAt,
        )
        val prnUpdatedDto = row.dto.copy(prnStatus = PrnValidationStatus.ALREADY_PAID, updatedAt = paidAt)
        repository.updateCollection(row.copy(dto = prnUpdatedDto))

        callbackDispatcher.dispatchCallback(
            merchantId = row.merchantId,
            accountId = row.accountId,
            signingKey = signingKey,
            targetUrl = serviceCallbackUrl,
            event = "payment.completed",
            payload = toServicePaymentCallbackPayload(prnUpdatedDto),
        )
    }

    private data class ValidatedCollectionInput(
        val method: TransactionMethod,
        val currency: String,
        val amountMinor: Long,
        val provider: PaymentProviderOptionDto,
        val normalizedMsisdn: String?,
        val redirectUrl: String?,
        val merchantReference: String,
    )

    private fun validateCollectionInputs(
        context: AuthenticatedMerchantContext,
        transactionMethodRaw: String,
        currencyRaw: String,
        amount: Double,
        providerCodeRaw: String,
        msisdnRaw: String?,
        redirectUrlRaw: String?,
        merchantReferenceRaw: String,
        customerEmail: String?,
        isServicePayment: Boolean,
    ): ValidatedCollectionInput {
        val method = when (transactionMethodRaw.trim().uppercase()) {
            "MOBILE_MONEY" -> TransactionMethod.MOBILE_MONEY
            "BANK_CARD", "CARD" -> TransactionMethod.BANK_CARD
            else -> throw CooperPayApiException.badRequest(
                message = "Invalid transaction_method '$transactionMethodRaw'. Supported values: MOBILE_MONEY, BANK_CARD (or CARD).",
                fieldErrors = listOf(FieldError("transaction_method", "INVALID_VALUE", "Use MOBILE_MONEY or BANK_CARD.")),
            )
        }

        val currency = currencyRaw.trim().uppercase()
        if (currency.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "currency should not be empty",
                fieldErrors = listOf(FieldError("currency", "REQUIRED", "currency should not be empty")),
            )
        }
        if (!ZambiaValidators.isSupportedCurrency(currency)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_CURRENCY,
                message = "Currency '$currency' is not supported on Cooper Pay. Supported currencies: ZMW, USD.",
            )
        }

        // Enforce merchant account capability enablement
        context.assertCapabilityEnabled(
            requestedCountryCode = context.countryCode,
            method = method,
            type = TransactionType.COLLECTION,
            currency = currency,
        )

        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "amount must be greater than zero.",
                fieldErrors = listOf(FieldError("amount", "INVALID_AMOUNT", "Provide a positive amount.")),
            )
        }

        val providers = CooperPayPaymentOptionsCatalog.listFor(
            countryCode = context.countryCode,
            currency = currency,
            transactionType = TransactionType.COLLECTION,
            enabledMethods = context.enabledTransactionMethods,
        )
        val provider = providers.firstOrNull {
            it.providerCode.equals(providerCodeRaw.trim(), ignoreCase = true) && it.transactionMethod == method
        } ?: throw CooperPayApiException.unprocessableEntity(
            errorCode = CooperPayErrorCode.INVALID_PROVIDER_CODE,
            message = "provider_code '$providerCodeRaw' is invalid or unavailable for $method in $currency. Query GET /data/payment-providers first.",
            fieldErrors = listOf(FieldError("provider_code", "INVALID_PROVIDER_CODE", "Use a provider_code returned by /data/payment-providers.")),
        )

        if (amount < provider.minAmount || amount > provider.maxAmount) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.AMOUNT_OUT_OF_LIMITS,
                message = "Amount $amount $currency is outside ${provider.providerName} limits (${provider.minAmount} - ${provider.maxAmount} $currency).",
                fieldErrors = listOf(FieldError("amount", "AMOUNT_OUT_OF_LIMITS", "Allowed range: ${provider.minAmount}..${provider.maxAmount}")),
            )
        }

        val normalizedMsisdn: String? = if (method == TransactionMethod.MOBILE_MONEY) {
            val rawPhone = msisdnRaw?.trim().orEmpty()
            if (rawPhone.isEmpty()) {
                throw CooperPayApiException.missingParameters(
                    message = "msisdn is required for MOBILE_MONEY collections.",
                    fieldErrors = listOf(FieldError("msisdn", "REQUIRED", "Provide customer mobile money number.")),
                )
            }
            val e164 = ZambiaValidators.normalizeZambianPhone(rawPhone)
                ?: throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                    message = "Invalid Zambian msisdn '$rawPhone'. Example: 260961000001 or 0961000001.",
                    fieldErrors = listOf(FieldError("msisdn", "INVALID_MSISDN", "Must be a valid Zambian number.")),
                )
            val prefix = e164.removePrefix("+260").take(2)
            if (provider.optionPrefixes.isNotEmpty() && prefix !in provider.optionPrefixes) {
                throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                    message = "MSISDN '$rawPhone' (prefix $prefix) does not match ${provider.providerName} prefixes ${provider.optionPrefixes}.",
                    fieldErrors = listOf(FieldError("msisdn", "PREFIX_MISMATCH", "Expected prefix in ${provider.optionPrefixes}.")),
                )
            }
            e164.removePrefix("+") // GovBill wire format e.g. "260961000001"
        } else {
            msisdnRaw?.trim()?.takeIf { it.isNotEmpty() }
        }

        val redirectUrl = redirectUrlRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (method == TransactionMethod.BANK_CARD && redirectUrl == null) {
            throw CooperPayApiException.missingParameters(
                message = "redirect_url is required for BANK_CARD collections.",
                fieldErrors = listOf(FieldError("redirect_url", "REQUIRED", "Provide HTTPS redirect_url for card checkout.")),
            )
        }
        if (redirectUrl != null && !ZambiaValidators.isValidCallbackUrl(redirectUrl, requireHttps = false)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "Invalid redirect_url '$redirectUrl'.",
                fieldErrors = listOf(FieldError("redirect_url", "INVALID_URL", "Provide a valid http(s) redirect_url.")),
            )
        }

        if (!customerEmail.isNullOrBlank() && !ZambiaValidators.isValidEmail(customerEmail)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "Invalid customer_email '$customerEmail'.",
                fieldErrors = listOf(FieldError("customer_email", "INVALID_EMAIL", "Provide a valid email address.")),
            )
        }

        val merchantRef = if (merchantReferenceRaw.isBlank() || merchantReferenceRaw.trim().equals("auto", ignoreCase = true)) {
            "MCTREF${randomRef(14)}"
        } else {
            merchantReferenceRaw.trim()
        }
        if (repository.existsMerchantReference(context.accountId, merchantRef)) {
            throw CooperPayApiException.conflict(
                errorCode = CooperPayErrorCode.DUPLICATE_MERCHANT_REFERENCE,
                message = "A collection with merchant_reference '$merchantRef' already exists for account '${context.accountCode}'.",
                fieldErrors = listOf(FieldError("merchant_reference", "DUPLICATE", "Use a unique merchant_reference or 'auto'.")),
            )
        }

        val amountMinor = BigDecimal.valueOf(amount)
            .setScale(2, RoundingMode.HALF_UP)
            .movePointRight(2)
            .longValueExact()

        return ValidatedCollectionInput(
            method = method,
            currency = currency,
            amountMinor = amountMinor,
            provider = provider,
            normalizedMsisdn = normalizedMsisdn,
            redirectUrl = redirectUrl,
            merchantReference = merchantRef,
        )
    }

    private data class ComputedFees(
        val chargeMinor: Long,
        val transactionAmountMinor: Long,
        val totalCreditMinor: Long,
    )

    private fun computeFees(
        requestAmountMinor: Long,
        method: TransactionMethod,
        chargeCustomer: Boolean,
        isServicePayment: Boolean,
    ): ComputedFees {
        // 3.0% Mobile Money, 3.5% Card, 2.5% PRN Service Payment
        val rateBps: Long = when {
            isServicePayment -> 250L
            method == TransactionMethod.BANK_CARD -> 350L
            else -> 300L
        }
        val chargeMinor = ((requestAmountMinor * rateBps) + 5_000L) / 10_000L
        val txnAmountMinor = if (chargeCustomer) requestAmountMinor + chargeMinor else requestAmountMinor
        val creditMinor = if (chargeCustomer) requestAmountMinor else (requestAmountMinor - chargeMinor).coerceAtLeast(0L)
        return ComputedFees(chargeMinor, txnAmountMinor, creditMinor)
    }

    private fun toCollectionCallbackPayload(d: CollectionTransactionDto): CooperPayCallbackPayload =
        CooperPayCallbackPayload(
            id = d.id,
            merchantReference = d.merchantReference,
            internalReference = d.internalReference,
            transactionType = "COLLECTION",
            requestCurrency = d.requestCurrency,
            requestAmount = d.requestAmount,
            transactionCurrency = d.transactionCurrency,
            transactionAmount = d.transactionAmount,
            transactionCharge = d.transactionCharge,
            chargeCustomer = d.chargeCustomer,
            providerCode = d.providerCode,
            transactionStatus = d.transactionStatus.name,
            statusMessage = d.statusMessage,
            transactionAccount = d.transactionAccount,
            customerName = d.customerName,
            institutionName = d.institutionName,
            totalCredit = d.totalCredit,
        )

    private fun toServicePaymentCallbackPayload(d: CollectionTransactionDto): CooperPayCallbackPayload =
        CooperPayCallbackPayload(
            id = d.id,
            merchantReference = d.merchantReference,
            internalReference = d.internalReference,
            transactionType = "SERVICE_PAYMENT",
            requestCurrency = d.requestCurrency,
            requestAmount = d.requestAmount,
            transactionCurrency = d.transactionCurrency,
            transactionAmount = d.transactionAmount,
            transactionCharge = d.transactionCharge,
            chargeCustomer = d.chargeCustomer,
            providerCode = d.providerCode,
            transactionStatus = d.transactionStatus.name,
            statusMessage = if (d.transactionStatus == CollectionStatus.COMPLETED) {
                "PRN ${d.prn} payment completed successfully"
            } else {
                d.statusMessage
            },
            transactionAccount = d.transactionAccount,
            accountNumber = d.prn,
            customerName = d.customerName,
            institutionName = "ZRA / Government MDA",
            totalCredit = d.totalCredit,
        )

    private fun buildSignedRedirectUrl(d: CollectionTransactionDto, signingKey: String): String? {
        val base = d.redirectUrl ?: return null
        val canonical = CooperPayWebhookSigner.buildRedirectCanonicalString(
            merchantReference = d.merchantReference,
            internalReference = d.internalReference,
            transactionStatus = d.transactionStatus.name,
        )
        val hmac = CooperPayWebhookSigner.signPayload(canonical, signingKey)
        val rsa = rsaKeyManager.signCanonical(canonical)
        val sep = if (base.contains("?")) "&" else "?"
        fun enc(v: String) = URLEncoder.encode(v, StandardCharsets.UTF_8.name())
        return "$base${sep}merchant_reference=${enc(d.merchantReference)}" +
            "&internal_reference=${enc(d.internalReference)}" +
            "&transaction_status=${enc(d.transactionStatus.name)}" +
            "&hmac_signature=${enc(hmac)}" +
            "&rsa_signature=${enc(rsa)}"
    }

    private suspend fun fiscalizeCollectionSale(
        stored: StoredCollectionRow,
        settings: MerchantAccountCallbackUrls?,
        issuedAt: String,
    ): ZraFiscalReceiptDto? {
        if (settings == null || !settings.zraSmartInvoiceEnabled) return null
        val pmtType = when (stored.dto.transactionMethod) {
            TransactionMethod.MOBILE_MONEY -> ZraPaymentTypeCode.MOBILE_MONEY
            TransactionMethod.BANK_CARD -> ZraPaymentTypeCode.DEBIT_AND_CREDIT_CARD
        }
        return zraSmartInvoiceService?.fiscalizePaymentSale(
            accountId = stored.accountId,
            sourcePaymentRef = stored.dto.internalReference,
            amountMajor = stored.dto.requestAmount,
            currency = stored.dto.requestCurrency,
            description = stored.dto.description ?: "Collection ${stored.dto.merchantReference}",
            customerName = stored.dto.customerName,
            paymentType = pmtType,
        ) ?: buildZraReceiptIfEnabled(settings, stored.dto.internalReference, issuedAt)
    }

    private fun buildZraReceiptIfEnabled(
        settings: MerchantAccountCallbackUrls?,
        internalRef: String,
        issuedAt: String,
    ): ZraFiscalReceiptDto? {
        if (settings == null || !settings.zraSmartInvoiceEnabled) return null
        val suffix = internalRef.takeLast(8).uppercase()
        val fiscalCode = "ZM-${settings.zraBranchId}-$suffix"
        return ZraFiscalReceiptDto(
            receiptNumber = "ZRA-SI-$suffix",
            fiscalCode = fiscalCode,
            tpin = settings.zraTpin,
            branchId = settings.zraBranchId,
            qrVerificationUrl = "https://sandbox-vsdc.zra.org.zm/verify/$fiscalCode",
            issuedAt = issuedAt,
        )
    }

    private fun randomRef(length: Int): String = buildString(length) {
        repeat(length) { append(refAlphabet[random.nextInt(refAlphabet.length)]) }
    }
}
