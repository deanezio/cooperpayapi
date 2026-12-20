package com.cooperpay.gateway.payments

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.wallets.WalletRepository
import com.cooperpay.gateway.zra.ZraSmartInvoiceService
import com.cooperpay.shared.AuthLevel
import com.cooperpay.shared.CancelPaymentIntentRequest
import com.cooperpay.shared.CaptureMethod
import com.cooperpay.shared.CapturePaymentIntentRequest
import com.cooperpay.shared.CardValidator
import com.cooperpay.shared.CompletePaymentActionRequest
import com.cooperpay.shared.ConfirmPaymentIntentRequest
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CreatePaymentIntentRequest
import com.cooperpay.shared.CreateRefundRequest
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.NextActionDto
import com.cooperpay.shared.NextActionType
import com.cooperpay.shared.PaymentIntentDto
import com.cooperpay.shared.PaymentIntentStatus
import com.cooperpay.shared.PaymentMethodSummaryDto
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.PaymentTokenDto
import com.cooperpay.shared.RefundDto
import com.cooperpay.shared.RefundStatus
import com.cooperpay.shared.SandboxProcessingDecision
import com.cooperpay.shared.SandboxTestCatalog
import com.cooperpay.shared.TokenizePaymentMethodRequest
import com.cooperpay.shared.TransactionEntryType
import com.cooperpay.shared.TransactionLedgerItemDto
import com.cooperpay.shared.TransactionListResponse
import com.cooperpay.shared.TransactionSummaryStatsDto
import com.cooperpay.shared.WebhookEventType
import com.cooperpay.shared.ZambiaValidators
import com.cooperpay.shared.ZraCreditNoteReasonCode
import com.cooperpay.shared.ZraFiscalReceiptDto
import com.cooperpay.shared.ZraPaymentTypeCode
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class PaymentService(
    private val repository: PaymentRepository,
    private val webhookService: WebhookService,
    private val walletRepository: WalletRepository? = null,
    private val zraSmartInvoiceService: ZraSmartInvoiceService? = null,
) {

    // ========================================================================
    // Tokenization
    // ========================================================================

    fun tokenizePaymentMethod(
        context: AuthenticatedMerchantContext,
        request: TokenizePaymentMethodRequest,
    ): PaymentTokenDto {
        val (summary, fingerprint) = when (request.type) {
            PaymentMethodType.CARD -> {
                val card = request.card ?: throw CooperPayApiException.missingParameters(
                    message = "Card details are required when type is CARD.",
                    fieldErrors = listOf(FieldError("card", "REQUIRED", "Provide 'card' object.")),
                )
                val validation = CardValidator.validateCard(
                    cardNumber = card.cardNumber,
                    expiryMonth = card.expiryMonth,
                    expiryYear = card.expiryYear,
                    cvc = card.cvc,
                    cardholderName = card.cardholderName,
                )
                if (!validation.valid) {
                    throw CooperPayApiException.unprocessableEntity(
                        errorCode = CooperPayErrorCode.INVALID_CARD_DETAILS,
                        message = validation.fieldErrors.firstOrNull()?.message ?: CooperPayErrorCode.INVALID_CARD_DETAILS.summary,
                        fieldErrors = validation.fieldErrors,
                    )
                }
                val summary = PaymentMethodSummaryDto(
                    type = PaymentMethodType.CARD,
                    displayLabel = "${validation.brand.displayName} •••• ${validation.last4}",
                    cardBrand = validation.brand,
                    cardLast4 = validation.last4,
                    cardExpiryMonth = card.expiryMonth,
                    cardExpiryYear = validation.normalizedExpiryYear,
                    cardholderName = card.cardholderName?.trim()?.takeIf { it.isNotEmpty() },
                )
                summary to "CARD:${validation.normalizedNumber}"
            }

            PaymentMethodType.MOBILE_MONEY -> {
                val momo = request.mobileMoney ?: throw CooperPayApiException.missingParameters(
                    message = "Mobile Money details are required when type is MOBILE_MONEY.",
                    fieldErrors = listOf(FieldError("mobileMoney", "REQUIRED", "Provide 'mobileMoney' object.")),
                )
                val normalizedPhone = ZambiaValidators.normalizeZambianPhone(momo.phoneNumber)
                    ?: throw CooperPayApiException.unprocessableEntity(
                        errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                        message = "Invalid Zambian mobile money number '${momo.phoneNumber}'. Use formats like 097XXXXXXX, 096XXXXXXX, 095XXXXXXX, or +260XXXXXXXXX.",
                        fieldErrors = listOf(FieldError("mobileMoney.phoneNumber", "INVALID_PHONE", "Invalid Zambian MSISDN.")),
                    )
                val detectedChannel = ZambiaValidators.detectMobileMoneyChannel(normalizedPhone)
                if (detectedChannel != null && detectedChannel != momo.provider.channel) {
                    throw CooperPayApiException.unprocessableEntity(
                        errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                        message = "Phone number $normalizedPhone belongs to ${detectedChannel.name}, not ${momo.provider.displayName}.",
                        fieldErrors = listOf(FieldError("mobileMoney.provider", "PROVIDER_MISMATCH", "Number prefix does not match selected provider.")),
                    )
                }
                val masked = SandboxTestCatalog.maskPhone(normalizedPhone)
                val summary = PaymentMethodSummaryDto(
                    type = PaymentMethodType.MOBILE_MONEY,
                    displayLabel = "${momo.provider.displayName} ($masked)",
                    mobileMoneyProvider = momo.provider,
                    maskedPhoneNumber = masked,
                )
                summary to "MOMO:${momo.provider.name}:$normalizedPhone"
            }

            PaymentMethodType.BANK_TRANSFER -> {
                val bank = request.bankTransfer ?: throw CooperPayApiException.missingParameters(
                    message = "Bank transfer details are required when type is BANK_TRANSFER.",
                    fieldErrors = listOf(FieldError("bankTransfer", "REQUIRED", "Provide 'bankTransfer' object.")),
                )
                if (bank.accountHolderName.isBlank()) {
                    throw CooperPayApiException.missingParameters(
                        message = "Account holder name is required for bank transfers.",
                        fieldErrors = listOf(FieldError("bankTransfer.accountHolderName", "REQUIRED", "Account holder name is required.")),
                    )
                }
                val acctDigits = bank.accountNumber?.filter { it.isDigit() }?.takeIf { it.length >= 4 }
                val last4 = acctDigits?.takeLast(4) ?: "0001"
                val summary = PaymentMethodSummaryDto(
                    type = PaymentMethodType.BANK_TRANSFER,
                    displayLabel = "${bank.rail.displayName} (${bank.bankName.trim()})",
                    bankTransferRail = bank.rail,
                    bankName = bank.bankName.trim(),
                    bankAccountLast4 = last4,
                )
                summary to "BANK:${bank.rail.name}:${bank.bankName.trim()}"
            }

            PaymentMethodType.DIGITAL_WALLET -> {
                val wallet = request.wallet ?: throw CooperPayApiException.missingParameters(
                    message = "Digital wallet details are required when type is DIGITAL_WALLET.",
                    fieldErrors = listOf(FieldError("wallet", "REQUIRED", "Provide 'wallet' object.")),
                )
                val handle = wallet.walletHandle.trim()
                if (handle.isBlank()) {
                    throw CooperPayApiException.missingParameters(
                        message = "Wallet handle (email or Cooper ID) is required.",
                        fieldErrors = listOf(FieldError("wallet.walletHandle", "REQUIRED", "Wallet handle is required.")),
                    )
                }
                val summary = PaymentMethodSummaryDto(
                    type = PaymentMethodType.DIGITAL_WALLET,
                    displayLabel = "${wallet.provider.displayName} ($handle)",
                    walletProvider = wallet.provider,
                    walletHandle = handle,
                )
                summary to "WALLET:${wallet.provider.name}:$handle"
            }
        }

        val token = PaymentTokenDto(
            id = "pm_${shortId()}",
            type = request.type,
            environment = context.environment,
            summary = summary,
            reusable = request.reusable,
            used = false,
            createdAt = Instant.now().toString(),
        )
        repository.insertToken(
            StoredPaymentToken(
                dto = token,
                merchantId = context.merchantId,
                accountId = context.accountId,
                sandboxFingerprint = fingerprint,
            ),
        )
        return token
    }

    fun getPaymentToken(context: AuthenticatedMerchantContext, tokenId: String): PaymentTokenDto {
        return repository.findTokenById(context.accountId, tokenId)?.dto
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.PAYMENT_TOKEN_NOT_FOUND,
                message = "Payment method token '$tokenId' was not found.",
            )
    }

    // ========================================================================
    // Payment Intents Lifecycle
    // ========================================================================

    suspend fun createPaymentIntent(
        context: AuthenticatedMerchantContext,
        request: CreatePaymentIntentRequest,
        idempotencyKey: String? = null,
    ): PaymentIntentDto {
        val currency = request.currency.trim().uppercase()
        val fieldErrors = mutableListOf<FieldError>()
        if (request.amountMinor <= 0L) {
            fieldErrors += FieldError("amountMinor", "INVALID_AMOUNT", "amountMinor must be greater than zero.")
        }
        if (!ZambiaValidators.isSupportedCurrency(currency)) {
            fieldErrors += FieldError("currency", "UNSUPPORTED_CURRENCY", "Supported currencies: ZMW, USD.")
        }
        val email = request.customerEmail
        if (!email.isNullOrBlank() && !ZambiaValidators.isValidEmail(email)) {
            fieldErrors += FieldError("customerEmail", "INVALID_EMAIL", "Provide a valid email address.")
        }
        if (fieldErrors.isNotEmpty()) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = fieldErrors.first().message,
                fieldErrors = fieldErrors,
            )
        }
        if (currency !in context.enabledCurrencies.map { it.uppercase() }) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Currency '$currency' is not enabled for merchant account '${context.accountCode}'.",
            )
        }

        val now = Instant.now().toString()
        val intentId = "pi_${shortId()}"
        val secret = "${intentId}_secret_${shortId()}"

        val attachedToken = request.paymentTokenId?.let { tokenId ->
            repository.findTokenById(context.accountId, tokenId)
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.PAYMENT_TOKEN_NOT_FOUND,
                    message = "Payment method token '$tokenId' was not found.",
                )
        }

        val initial = PaymentIntentDto(
            id = intentId,
            clientSecret = secret,
            merchantId = context.merchantId,
            accountId = context.accountId,
            environment = context.environment,
            amountMinor = request.amountMinor,
            currency = currency,
            captureMethod = request.captureMethod,
            status = if (attachedToken != null) {
                PaymentIntentStatus.REQUIRES_CONFIRMATION
            } else {
                PaymentIntentStatus.REQUIRES_PAYMENT_METHOD
            },
            description = request.description?.trim()?.takeIf { it.isNotEmpty() },
            customerEmail = request.customerEmail?.trim()?.takeIf { it.isNotEmpty() },
            customerName = request.customerName?.trim()?.takeIf { it.isNotEmpty() },
            paymentTokenId = attachedToken?.dto?.id,
            paymentMethod = attachedToken?.dto?.summary,
            idempotencyKey = idempotencyKey?.trim()?.takeIf { it.isNotEmpty() },
            metadata = request.metadata,
            createdAt = now,
            updatedAt = now,
        )

        repository.insertPaymentIntent(initial)
        emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_CREATED, initial)

        return if (request.confirm && attachedToken != null) {
            confirmPaymentIntent(
                context = context,
                intentId = initial.id,
                request = ConfirmPaymentIntentRequest(
                    clientSecret = initial.clientSecret,
                    paymentTokenId = attachedToken.dto.id,
                ),
            )
        } else {
            initial
        }
    }

    fun getPaymentIntent(
        context: AuthenticatedMerchantContext,
        intentId: String,
        clientSecret: String?,
    ): PaymentIntentDto {
        val intent = requireIntent(context, intentId)
        assertClientSecretIfPublicKey(context, intent, clientSecret)
        return intent
    }

    suspend fun confirmPaymentIntent(
        context: AuthenticatedMerchantContext,
        intentId: String,
        request: ConfirmPaymentIntentRequest,
    ): PaymentIntentDto {
        val intent = requireIntent(context, intentId)
        assertClientSecretIfPublicKey(context, intent, request.clientSecret)

        if (intent.status !in setOf(
                PaymentIntentStatus.REQUIRES_PAYMENT_METHOD,
                PaymentIntentStatus.REQUIRES_CONFIRMATION,
                PaymentIntentStatus.FAILED,
            )
        ) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Payment intent '${intent.id}' cannot be confirmed in status '${intent.status}'.",
            )
        }

        val inlinePaymentMethod = request.paymentMethod
        val requestedTokenId = request.paymentTokenId
        val attachedIntentTokenId = intent.paymentTokenId
        val resolvedToken: StoredPaymentToken = when {
            inlinePaymentMethod != null -> {
                val created = tokenizePaymentMethod(context, inlinePaymentMethod)
                repository.findTokenById(context.accountId, created.id)!!
            }
            !requestedTokenId.isNullOrBlank() -> {
                repository.findTokenById(context.accountId, requestedTokenId.trim())
                    ?: throw CooperPayApiException.notFound(
                        errorCode = CooperPayErrorCode.PAYMENT_TOKEN_NOT_FOUND,
                        message = "Payment token '$requestedTokenId' was not found.",
                    )
            }
            !attachedIntentTokenId.isNullOrBlank() -> {
                repository.findTokenById(context.accountId, attachedIntentTokenId)
                    ?: throw CooperPayApiException.notFound(
                        errorCode = CooperPayErrorCode.PAYMENT_TOKEN_NOT_FOUND,
                        message = "Attached payment token '$attachedIntentTokenId' was not found.",
                    )
            }
            else -> throw CooperPayApiException.missingParameters(
                message = "Provide either 'paymentTokenId' or inline 'paymentMethod' to confirm this payment intent.",
                fieldErrors = listOf(FieldError("paymentTokenId", "REQUIRED", "Payment method or token is required.")),
            )
        }

        if (resolvedToken.dto.type == PaymentMethodType.MOBILE_MONEY && intent.currency != "ZMW") {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_CURRENCY,
                message = "Zambian Mobile Money collections only support ZMW currency (got '${intent.currency}').",
                fieldErrors = listOf(FieldError("currency", "MOBILE_MONEY_ZMW_ONLY", "Use ZMW for Mobile Money.")),
            )
        }

        if (!resolvedToken.dto.reusable) {
            repository.markTokenUsed(resolvedToken.dto.id)
        }

        val decision = evaluateTokenDecision(resolvedToken)
        val now = Instant.now().toString()

        return when (decision) {
            is SandboxProcessingDecision.Approve -> {
                val updated = finalizeApproval(
                    context = context,
                    intent = intent.copy(
                        paymentTokenId = resolvedToken.dto.id,
                        paymentMethod = resolvedToken.dto.summary,
                        nextAction = null,
                        failureCode = null,
                        failureMessage = null,
                        updatedAt = now,
                    ),
                )
                repository.updatePaymentIntent(updated)
                val eventType = if (updated.status == PaymentIntentStatus.REQUIRES_CAPTURE) {
                    WebhookEventType.PAYMENT_INTENT_AUTHORIZED
                } else {
                    WebhookEventType.PAYMENT_INTENT_SUCCEEDED
                }
                emitIntentEvent(context, eventType, updated)
                updated
            }

            is SandboxProcessingDecision.RequireThreeDs -> {
                val challengeId = "3ds_${shortId()}"
                val updated = intent.copy(
                    status = PaymentIntentStatus.REQUIRES_ACTION,
                    paymentTokenId = resolvedToken.dto.id,
                    paymentMethod = resolvedToken.dto.summary,
                    failureCode = null,
                    failureMessage = null,
                    nextAction = NextActionDto(
                        type = NextActionType.THREE_DS_CHALLENGE,
                        challengeId = challengeId,
                        title = "3D Secure 2 Verification",
                        instructions = "Enter the 6-digit one-time passcode (OTP) from your issuing bank to authenticate this card.",
                        sandboxHint = decision.otpHint,
                        acsUrl = "https://sandbox-acs.cooperpay.co.zm/3ds2/challenge/$challengeId",
                        expiresAt = Instant.now().plus(10, ChronoUnit.MINUTES).toString(),
                    ),
                    updatedAt = now,
                )
                repository.updatePaymentIntent(updated)
                emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_REQUIRES_ACTION, updated)
                updated
            }

            is SandboxProcessingDecision.RequireMobileMoneyPrompt -> {
                val challengeId = "momo_${shortId()}"
                val updated = intent.copy(
                    status = PaymentIntentStatus.REQUIRES_ACTION,
                    paymentTokenId = resolvedToken.dto.id,
                    paymentMethod = resolvedToken.dto.summary,
                    failureCode = null,
                    failureMessage = null,
                    nextAction = NextActionDto(
                        type = NextActionType.MOBILE_MONEY_PROMPT,
                        challengeId = challengeId,
                        title = "${decision.provider.displayName} Push Prompt",
                        instructions = "A payment prompt has been sent to ${resolvedToken.dto.summary.maskedPhoneNumber}. Approve on your handset or enter your sandbox Mobile Money PIN below.",
                        sandboxHint = decision.pinHint,
                        ussdCode = decision.provider.ussdCode,
                        expiresAt = Instant.now().plus(5, ChronoUnit.MINUTES).toString(),
                    ),
                    updatedAt = now,
                )
                repository.updatePaymentIntent(updated)
                emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_REQUIRES_ACTION, updated)
                updated
            }

            is SandboxProcessingDecision.RequireBankTransferInstructions -> {
                val challengeId = "bnk_${shortId()}"
                val ref = "CP-${intent.id.removePrefix("pi_").take(8).uppercase()}"
                val updated = intent.copy(
                    status = PaymentIntentStatus.REQUIRES_ACTION,
                    paymentTokenId = resolvedToken.dto.id,
                    paymentMethod = resolvedToken.dto.summary,
                    failureCode = null,
                    failureMessage = null,
                    nextAction = NextActionDto(
                        type = NextActionType.BANK_TRANSFER_INSTRUCTIONS,
                        challengeId = challengeId,
                        title = "${decision.rail.displayName} Instructions",
                        instructions = "Transfer the exact amount using the reference code below. In Sandbox mode, tap 'Simulate Settlement' to complete instantly.",
                        sandboxHint = "Sandbox bank settlement settles immediately upon confirmation.",
                        bankAccountName = "Cooper Pay Zambia Settlement Trust",
                        bankAccountNumber = "01009948271001",
                        bankRoutingCode = when (decision.rail) {
                            com.cooperpay.shared.BankTransferRail.ZAMBIA_NFS_INSTANT -> "ZNCOZMLU"
                            com.cooperpay.shared.BankTransferRail.ACH -> "021000021"
                            com.cooperpay.shared.BankTransferRail.SEPA -> "COOPZMLUXXX"
                            com.cooperpay.shared.BankTransferRail.FASTER_PAYMENTS -> "04-00-75"
                        },
                        bankReference = ref,
                        expiresAt = Instant.now().plus(30, ChronoUnit.MINUTES).toString(),
                    ),
                    updatedAt = now,
                )
                repository.updatePaymentIntent(updated)
                emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_REQUIRES_ACTION, updated)
                updated
            }

            is SandboxProcessingDecision.Decline -> {
                val updated = intent.copy(
                    status = PaymentIntentStatus.FAILED,
                    paymentTokenId = resolvedToken.dto.id,
                    paymentMethod = resolvedToken.dto.summary,
                    nextAction = null,
                    failureCode = decision.code,
                    failureMessage = decision.message,
                    updatedAt = now,
                )
                repository.updatePaymentIntent(updated)
                emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_FAILED, updated)
                updated
            }
        }
    }

    suspend fun completePaymentAction(
        context: AuthenticatedMerchantContext,
        intentId: String,
        request: CompletePaymentActionRequest,
    ): PaymentIntentDto {
        val intent = requireIntent(context, intentId)
        assertClientSecretIfPublicKey(context, intent, request.clientSecret)

        if (intent.status != PaymentIntentStatus.REQUIRES_ACTION || intent.nextAction == null) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Payment intent '${intent.id}' does not currently require customer action.",
            )
        }

        val action = intent.nextAction!!
        if (!request.challengeId.isNullOrBlank() && request.challengeId != action.challengeId) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.AUTHENTICATION_FAILED,
                message = "Challenge ID '${request.challengeId}' does not match active action '${action.challengeId}'.",
            )
        }

        val now = Instant.now().toString()
        val otp = request.otpOrPin?.trim()

        val authSucceeded = when (action.type) {
            NextActionType.THREE_DS_CHALLENGE ->
                request.approved && otp == SandboxTestCatalog.THREE_DS_APPROVE_OTP

            NextActionType.MOBILE_MONEY_PROMPT ->
                request.approved && (otp.isNullOrEmpty() || otp == SandboxTestCatalog.MOBILE_MONEY_APPROVE_PIN)

            NextActionType.BANK_TRANSFER_INSTRUCTIONS,
            NextActionType.WALLET_AUTHORIZATION,
            -> request.approved
        }

        if (!authSucceeded) {
            val (code, msg) = when (action.type) {
                NextActionType.THREE_DS_CHALLENGE ->
                    "three_ds_authentication_failed" to "3DS2 verification failed. Use sandbox OTP ${SandboxTestCatalog.THREE_DS_APPROVE_OTP} to succeed."
                NextActionType.MOBILE_MONEY_PROMPT ->
                    "mobile_money_rejected" to "Mobile Money prompt was rejected or PIN did not match (sandbox PIN: ${SandboxTestCatalog.MOBILE_MONEY_APPROVE_PIN})."
                NextActionType.BANK_TRANSFER_INSTRUCTIONS ->
                    "bank_transfer_canceled" to "Bank transfer settlement was canceled by the customer."
                NextActionType.WALLET_AUTHORIZATION ->
                    "wallet_auth_failed" to "Digital wallet authorization was canceled."
            }
            val failed = intent.copy(
                status = PaymentIntentStatus.FAILED,
                nextAction = null,
                failureCode = code,
                failureMessage = msg,
                updatedAt = now,
            )
            repository.updatePaymentIntent(failed)
            emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_FAILED, failed)
            return failed
        }

        val approvedIntent = finalizeApproval(
            context = context,
            intent = intent.copy(
                nextAction = null,
                failureCode = null,
                failureMessage = null,
                updatedAt = now,
            ),
        )
        repository.updatePaymentIntent(approvedIntent)
        val eventType = if (approvedIntent.status == PaymentIntentStatus.REQUIRES_CAPTURE) {
            WebhookEventType.PAYMENT_INTENT_AUTHORIZED
        } else {
            WebhookEventType.PAYMENT_INTENT_SUCCEEDED
        }
        emitIntentEvent(context, eventType, approvedIntent)
        return approvedIntent
    }

    suspend fun capturePaymentIntent(
        context: AuthenticatedMerchantContext,
        intentId: String,
        request: CapturePaymentIntentRequest,
    ): PaymentIntentDto {
        val intent = requireIntent(context, intentId)
        if (intent.status != PaymentIntentStatus.REQUIRES_CAPTURE) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Payment intent '${intent.id}' cannot be captured in status '${intent.status}'. Only REQUIRES_CAPTURE intents can be captured.",
            )
        }

        val amountToCapture = request.amountToCaptureMinor ?: intent.amountAuthorizedMinor
        if (amountToCapture <= 0L) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "amountToCaptureMinor must be greater than zero.",
            )
        }
        if (amountToCapture > intent.amountAuthorizedMinor) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.CAPTURE_AMOUNT_EXCEEDS_AUTHORIZED,
                message = "Requested capture ($amountToCapture) exceeds authorized amount (${intent.amountAuthorizedMinor}).",
            )
        }

        val now = Instant.now().toString()
        val fiscalReceipt = fiscalizeIntentSale(context, intent, amountToCapture, now)
        val captured = intent.copy(
            status = PaymentIntentStatus.SUCCEEDED,
            amountCapturedMinor = amountToCapture,
            zraFiscalReceipt = fiscalReceipt,
            updatedAt = now,
        )
        repository.updatePaymentIntent(captured)
        walletRepository?.recordCapturedCollection(
            merchantId = context.merchantId,
            accountId = context.accountId,
            currency = captured.currency,
            capturedAmountMinor = amountToCapture,
            applyCardRollingReserve = captured.paymentMethod?.type == PaymentMethodType.CARD,
            releaseUnclearedMinor = intent.amountAuthorizedMinor,
        )
        emitIntentEvent(context, WebhookEventType.CHARGE_CAPTURED, captured)
        emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_SUCCEEDED, captured)
        return captured
    }

    suspend fun cancelPaymentIntent(
        context: AuthenticatedMerchantContext,
        intentId: String,
        request: CancelPaymentIntentRequest?,
    ): PaymentIntentDto {
        val intent = requireIntent(context, intentId)
        if (!intent.canCancel) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Payment intent '${intent.id}' cannot be canceled/voided in status '${intent.status}'. Use refunds for SUCCEEDED payments.",
            )
        }

        val now = Instant.now().toString()
        val canceled = intent.copy(
            status = PaymentIntentStatus.CANCELED,
            amountAuthorizedMinor = 0L,
            nextAction = null,
            failureCode = "canceled",
            failureMessage = request?.reason?.trim()?.takeIf { it.isNotEmpty() } ?: "Canceled by merchant",
            updatedAt = now,
        )
        repository.updatePaymentIntent(canceled)
        if (intent.status == PaymentIntentStatus.REQUIRES_CAPTURE && intent.amountAuthorizedMinor > 0L) {
            walletRepository?.releaseAuthorizationHold(
                accountId = context.accountId,
                currency = intent.currency,
                amountMinor = intent.amountAuthorizedMinor,
            )
        }
        emitIntentEvent(context, WebhookEventType.PAYMENT_INTENT_CANCELED, canceled)
        return canceled
    }

    // ========================================================================
    // Refunds
    // ========================================================================

    suspend fun createRefund(
        context: AuthenticatedMerchantContext,
        request: CreateRefundRequest,
    ): RefundDto {
        val intent = requireIntent(context, request.paymentIntentId)
        if (intent.status != PaymentIntentStatus.SUCCEEDED) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.INVALID_PAYMENT_STATE,
                message = "Refunds can only be issued for SUCCEEDED payments (current status: ${intent.status}).",
            )
        }

        val remaining = intent.refundableAmountMinor
        val refundAmount = request.amountMinor ?: remaining
        if (refundAmount <= 0L) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "Refund amount must be greater than zero.",
            )
        }
        if (refundAmount > remaining) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.REFUND_AMOUNT_EXCEEDS_AVAILABLE,
                message = "Requested refund ($refundAmount) exceeds remaining refundable balance ($remaining).",
            )
        }

        val now = Instant.now().toString()
        val refundId = "re_${shortId()}"
        val zraCreditNote = if (context.zraSmartInvoiceEnabled) {
            val cn = zraSmartInvoiceService?.fiscalizeRefundCreditNote(
                accountId = context.accountId,
                sourcePaymentRef = intent.id,
                sourceRefundRef = refundId,
                refundAmountMajor = refundAmount / 100.0,
                currency = intent.currency,
                reason = ZraCreditNoteReasonCode.REFUND,
            )
            cn?.cisInvcNo ?: "ZRA-CN-${context.zraBranchId}-${refundId.removePrefix("re_").take(8).uppercase()}"
        } else {
            null
        }

        val refund = RefundDto(
            id = refundId,
            paymentIntentId = intent.id,
            merchantId = context.merchantId,
            accountId = context.accountId,
            amountMinor = refundAmount,
            currency = intent.currency,
            status = RefundStatus.SUCCEEDED,
            reason = request.reason,
            notes = request.notes?.trim()?.takeIf { it.isNotEmpty() },
            zraCreditNoteNumber = zraCreditNote,
            createdAt = now,
        )
        val updatedIntent = intent.copy(
            amountRefundedMinor = intent.amountRefundedMinor + refundAmount,
            updatedAt = now,
        )

        repository.insertRefundAndUpdateIntent(refund, updatedIntent)
        walletRepository?.recordRefundDebit(
            merchantId = context.merchantId,
            accountId = context.accountId,
            currency = refund.currency,
            refundAmountMinor = refund.amountMinor,
        )

        val refundJson = CooperPayJson.encodeToString(RefundDto.serializer(), refund)
        webhookService.emitEvent(context, WebhookEventType.REFUND_CREATED, refund.id, refundJson)
        webhookService.emitEvent(context, WebhookEventType.REFUND_SUCCEEDED, refund.id, refundJson)

        return refund
    }

    fun getRefund(context: AuthenticatedMerchantContext, refundId: String): RefundDto =
        repository.findRefundById(context.accountId, refundId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.REFUND_NOT_FOUND,
                message = "Refund '$refundId' was not found.",
            )

    fun listRefunds(context: AuthenticatedMerchantContext, paymentIntentId: String? = null): List<RefundDto> =
        repository.listRefunds(context.accountId, paymentIntentId)

    // ========================================================================
    // Queries & Transaction Ledger
    // ========================================================================

    fun listPaymentIntents(
        context: AuthenticatedMerchantContext,
        status: PaymentIntentStatus? = null,
        method: PaymentMethodType? = null,
    ): List<PaymentIntentDto> = repository.listPaymentIntents(context.accountId, status, method)

    fun listTransactions(
        context: AuthenticatedMerchantContext,
        status: PaymentIntentStatus? = null,
        method: PaymentMethodType? = null,
    ): TransactionListResponse {
        val allIntents = repository.listPaymentIntents(context.accountId)
        val filteredIntents = allIntents.filter { intent ->
            (status == null || intent.status == status) &&
                (method == null || intent.paymentMethod?.type == method)
        }
        val allRefunds = repository.listRefunds(context.accountId)
        val intentById = allIntents.associateBy { it.id }

        val capturedByCurrency = mutableMapOf<String, Long>()
        val holdByCurrency = mutableMapOf<String, Long>()
        val refundedByCurrency = mutableMapOf<String, Long>()
        for (intent in allIntents) {
            if (intent.amountCapturedMinor > 0) {
                capturedByCurrency[intent.currency] = (capturedByCurrency[intent.currency] ?: 0L) + intent.amountCapturedMinor
            }
            if (intent.status == PaymentIntentStatus.REQUIRES_CAPTURE && intent.amountAuthorizedMinor > 0) {
                holdByCurrency[intent.currency] = (holdByCurrency[intent.currency] ?: 0L) + intent.amountAuthorizedMinor
            }
            if (intent.amountRefundedMinor > 0) {
                refundedByCurrency[intent.currency] = (refundedByCurrency[intent.currency] ?: 0L) + intent.amountRefundedMinor
            }
        }

        val stats = TransactionSummaryStatsDto(
            totalIntents = allIntents.size,
            succeededCount = allIntents.count { it.status == PaymentIntentStatus.SUCCEEDED },
            requiresCaptureCount = allIntents.count { it.status == PaymentIntentStatus.REQUIRES_CAPTURE },
            failedCount = allIntents.count { it.status == PaymentIntentStatus.FAILED },
            canceledCount = allIntents.count { it.status == PaymentIntentStatus.CANCELED },
            totalCapturedMinorByCurrency = capturedByCurrency,
            totalAuthorizedHoldMinorByCurrency = holdByCurrency,
            totalRefundedMinorByCurrency = refundedByCurrency,
        )

        val ledger = buildList {
            for (intent in filteredIntents) {
                add(
                    TransactionLedgerItemDto(
                        id = "txn_${intent.id}",
                        entryType = when (intent.status) {
                            PaymentIntentStatus.CANCELED -> TransactionEntryType.VOID
                            else -> TransactionEntryType.PAYMENT
                        },
                        paymentIntentId = intent.id,
                        amountMinor = if (intent.amountCapturedMinor > 0) intent.amountCapturedMinor else intent.amountMinor,
                        currency = intent.currency,
                        status = intent.status.name,
                        paymentMethodLabel = intent.paymentMethod?.displayLabel ?: "Unassigned",
                        paymentMethodType = intent.paymentMethod?.type,
                        description = intent.description,
                        customerEmail = intent.customerEmail,
                        createdAt = intent.createdAt,
                    ),
                )
            }
            for (refund in allRefunds) {
                val parent = intentById[refund.paymentIntentId]
                if (method != null && parent?.paymentMethod?.type != method) continue
                add(
                    TransactionLedgerItemDto(
                        id = "txn_${refund.id}",
                        entryType = TransactionEntryType.REFUND,
                        paymentIntentId = refund.paymentIntentId,
                        refundId = refund.id,
                        amountMinor = -refund.amountMinor,
                        currency = refund.currency,
                        status = refund.status.name,
                        paymentMethodLabel = parent?.paymentMethod?.displayLabel ?: "Refund",
                        paymentMethodType = parent?.paymentMethod?.type,
                        description = "Refund (${refund.reason.displayName})",
                        customerEmail = parent?.customerEmail,
                        createdAt = refund.createdAt,
                    ),
                )
            }
        }.sortedByDescending { it.createdAt }

        return TransactionListResponse(
            stats = stats,
            intents = filteredIntents,
            refunds = allRefunds,
            ledger = ledger,
        )
    }

    // ========================================================================
    // Helpers
    // ========================================================================

    private fun evaluateTokenDecision(token: StoredPaymentToken): SandboxProcessingDecision {
        val fp = token.sandboxFingerprint
        return when (token.dto.type) {
            PaymentMethodType.CARD -> SandboxTestCatalog.evaluateCard(fp.removePrefix("CARD:"))
            PaymentMethodType.MOBILE_MONEY -> {
                val parts = fp.split(":", limit = 3)
                val provider = token.dto.summary.mobileMoneyProvider
                    ?: com.cooperpay.shared.MobileMoneyProvider.MTN_MOMO_ZM
                val phone = parts.getOrElse(2) { "" }
                SandboxTestCatalog.evaluateMobileMoney(provider, phone)
            }
            PaymentMethodType.BANK_TRANSFER -> {
                val rail = token.dto.summary.bankTransferRail
                    ?: com.cooperpay.shared.BankTransferRail.ZAMBIA_NFS_INSTANT
                SandboxProcessingDecision.RequireBankTransferInstructions(rail)
            }
            PaymentMethodType.DIGITAL_WALLET -> SandboxProcessingDecision.Approve
        }
    }

    private suspend fun finalizeApproval(
        context: AuthenticatedMerchantContext,
        intent: PaymentIntentDto,
    ): PaymentIntentDto {
        return when (intent.captureMethod) {
            CaptureMethod.AUTOMATIC -> {
                walletRepository?.recordCapturedCollection(
                    merchantId = context.merchantId,
                    accountId = context.accountId,
                    currency = intent.currency,
                    capturedAmountMinor = intent.amountMinor,
                    applyCardRollingReserve = intent.paymentMethod?.type == PaymentMethodType.CARD,
                    releaseUnclearedMinor = 0L,
                )
                val receipt = fiscalizeIntentSale(context, intent, intent.amountMinor, intent.updatedAt)
                intent.copy(
                    status = PaymentIntentStatus.SUCCEEDED,
                    amountAuthorizedMinor = intent.amountMinor,
                    amountCapturedMinor = intent.amountMinor,
                    zraFiscalReceipt = receipt,
                )
            }
            CaptureMethod.MANUAL -> {
                walletRepository?.recordAuthorizationHold(
                    merchantId = context.merchantId,
                    accountId = context.accountId,
                    currency = intent.currency,
                    amountMinor = intent.amountMinor,
                )
                intent.copy(
                    status = PaymentIntentStatus.REQUIRES_CAPTURE,
                    amountAuthorizedMinor = intent.amountMinor,
                    amountCapturedMinor = 0L,
                )
            }
        }
    }

    private suspend fun fiscalizeIntentSale(
        context: AuthenticatedMerchantContext,
        intent: PaymentIntentDto,
        capturedAmountMinor: Long,
        issuedAt: String,
    ): ZraFiscalReceiptDto? {
        if (!context.zraSmartInvoiceEnabled) return null
        val pmtType = when (intent.paymentMethod?.type) {
            PaymentMethodType.MOBILE_MONEY -> ZraPaymentTypeCode.MOBILE_MONEY
            PaymentMethodType.CARD -> ZraPaymentTypeCode.DEBIT_AND_CREDIT_CARD
            else -> ZraPaymentTypeCode.OTHER
        }
        return zraSmartInvoiceService?.fiscalizePaymentSale(
            accountId = context.accountId,
            sourcePaymentRef = intent.id,
            amountMajor = capturedAmountMinor / 100.0,
            currency = intent.currency,
            description = intent.description,
            customerName = intent.customerName,
            paymentType = pmtType,
        ) ?: buildZraReceiptIfEnabled(context, intent.id, issuedAt)
    }

    private fun buildZraReceiptIfEnabled(
        context: AuthenticatedMerchantContext,
        intentId: String,
        issuedAt: String,
    ): ZraFiscalReceiptDto? {
        if (!context.zraSmartInvoiceEnabled) return null
        val suffix = intentId.removePrefix("pi_").take(8).uppercase()
        val fiscalCode = "ZM-${context.zraBranchId}-$suffix"
        return ZraFiscalReceiptDto(
            receiptNumber = "ZRA-SI-$suffix",
            fiscalCode = fiscalCode,
            tpin = context.zraTpin,
            branchId = context.zraBranchId,
            qrVerificationUrl = "https://sandbox-vsdc.zra.org.zm/verify/$fiscalCode",
            issuedAt = issuedAt,
        )
    }

    private fun requireIntent(context: AuthenticatedMerchantContext, intentId: String): PaymentIntentDto =
        repository.findPaymentIntentById(context.accountId, intentId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.PAYMENT_INTENT_NOT_FOUND,
                message = "Payment intent '$intentId' was not found for account '${context.accountCode}'.",
            )

    private fun assertClientSecretIfPublicKey(
        context: AuthenticatedMerchantContext,
        intent: PaymentIntentDto,
        providedClientSecret: String?,
    ) {
        if (context.authLevel == AuthLevel.PUBLIC_AND_SECRET_KEY) return
        if (providedClientSecret.isNullOrBlank() || providedClientSecret.trim() != intent.clientSecret) {
            throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.INVALID_CLIENT_SECRET,
                message = "Valid 'clientSecret' is required when accessing or confirming a payment intent with only a public-key.",
                fieldErrors = listOf(FieldError("clientSecret", "INVALID_CLIENT_SECRET", "Provide matching clientSecret.")),
            )
        }
    }

    private suspend fun emitIntentEvent(
        context: AuthenticatedMerchantContext,
        type: WebhookEventType,
        intent: PaymentIntentDto,
    ) {
        val json = CooperPayJson.encodeToString(PaymentIntentDto.serializer(), intent)
        webhookService.emitEvent(context, type, intent.id, json)
    }

    private fun shortId(): String = UUID.randomUUID().toString().replace("-", "").take(20)
}
