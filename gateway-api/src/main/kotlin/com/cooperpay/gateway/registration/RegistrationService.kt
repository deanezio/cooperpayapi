package com.cooperpay.gateway.registration

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.shared.AccountCredentialsResponse
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CreateMerchantAccountRequest
import com.cooperpay.shared.DocumentReviewStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.GenerateNewKeysRequest
import com.cooperpay.shared.GenerateSecretKeyRequest
import com.cooperpay.shared.MerchantAccountDto
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.MerchantSummaryDto
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.PaymentChannel
import com.cooperpay.shared.ProvisionCredentialsRequest
import com.cooperpay.shared.ProvisionedCredentialDto
import com.cooperpay.shared.RegeneratedKeySetResponse
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.RegistrationRequirementsResponse
import com.cooperpay.shared.SubmitKycDocumentRequest
import com.cooperpay.shared.SupportedCountriesRegistry
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import com.cooperpay.shared.UpdateMerchantAccountRequest
import com.cooperpay.shared.ZambiaValidators
import com.cooperpay.shared.ZraSmartInvoiceConfig

class RegistrationService(
    private val repository: MerchantRepository,
    private val config: GatewayConfig,
) {
    fun getRegistrationRequirements(
        businessType: BusinessType,
        smartInvoiceEnabled: Boolean,
    ): RegistrationRequirementsResponse = RegistrationRequirementsResponse(
        platformName = CooperPayConstants.PLATFORM_NAME,
        complianceEmail = CooperPayConstants.COMPLIANCE_EMAIL,
        sandboxBaseUrl = CooperPayConstants.SANDBOX_BASE_URL,
        productionBaseUrl = CooperPayConstants.PRODUCTION_BASE_URL,
        apiVersionHeader = CooperPayConstants.API_VERSION_HEADER,
        currentApiVersion = CooperPayConstants.CURRENT_API_VERSION,
        businessType = businessType,
        smartInvoiceEnabled = smartInvoiceEnabled,
        supportedPaymentChannels = PaymentChannel.entries,
        requiredDocuments = ZambiaValidators.requiredDocumentsFor(businessType, smartInvoiceEnabled),
        zraSmartInvoiceFields = listOf(
            "tpin (10-digit ZRA Taxpayer Identification Number)",
            "bhfId (3-digit ZRA Branch Office Identifier, e.g. '000' for Head Office)",
            "dvcSrlNo (ZRA VSDC/OSCU Device Serial Number registered on the ZRA Smart Invoice Portal)",
        ),
        onboardingSteps = listOf(
            "1. Register your entity via POST /api/merchants/register or email ${CooperPayConstants.COMPLIANCE_EMAIL}.",
            "2. Submit all mandatory Zambian compliance/KYC documents via POST /api/merchants/{merchantId}/documents (or email).",
            "3. Cooper Pay Compliance performs due-diligence and approves Sandbox access for UAT.",
            "4. Integrate and complete UAT on ${CooperPayConstants.SANDBOX_BASE_URL} (including webhook & ZRA Smart Invoice tests).",
            "5. Receive Production approval and live credentials for ${CooperPayConstants.PRODUCTION_BASE_URL}.",
        ),
    )

    fun registerMerchant(request: MerchantRegistrationRequest): MerchantOnboardingProfileDto {
        val missingErrors = mutableListOf<FieldError>()
        val semanticErrors = mutableListOf<FieldError>()

        if (request.businessName.isBlank()) {
            missingErrors += FieldError("businessName", "REQUIRED", "Business or MDA name is required.")
        }
        if (request.zraTpin.isBlank()) {
            missingErrors += FieldError("zraTpin", "REQUIRED", "ZRA TPIN is required.")
        } else if (!ZambiaValidators.isValidZraTpin(request.zraTpin)) {
            semanticErrors += FieldError("zraTpin", "INVALID_TPIN", "ZRA TPIN must be exactly 10 numeric digits.")
        }
        if (request.contactFullName.isBlank()) {
            missingErrors += FieldError("contactFullName", "REQUIRED", "Primary contact full name is required.")
        }
        if (request.contactEmail.isBlank()) {
            missingErrors += FieldError("contactEmail", "REQUIRED", "Primary contact email address is required.")
        } else if (!ZambiaValidators.isValidEmail(request.contactEmail)) {
            semanticErrors += FieldError("contactEmail", "INVALID_EMAIL", "Provide a valid contact email address.")
        }

        val normalizedPhone = if (request.contactPhone.isBlank()) {
            missingErrors += FieldError("contactPhone", "REQUIRED", "Primary contact phone number is required.")
            null
        } else {
            val normalized = ZambiaValidators.normalizeZambianPhone(request.contactPhone)
            if (normalized == null) {
                semanticErrors += FieldError(
                    "contactPhone",
                    "INVALID_ZAMBIAN_PHONE",
                    "Provide a valid Zambian mobile number (MTN, Airtel, or Zamtel, e.g. +260971234567 or 0961234567).",
                )
            }
            normalized
        }

        if (request.physicalAddress.isBlank()) {
            missingErrors += FieldError("physicalAddress", "REQUIRED", "Physical business address is required.")
        }
        if (request.province.isBlank()) {
            missingErrors += FieldError("province", "REQUIRED", "Province is required (e.g. Lusaka, Copperbelt).")
        }
        if (request.district.isBlank()) {
            missingErrors += FieldError("district", "REQUIRED", "District is required (e.g. Lusaka, Ndola, Kitwe).")
        }
        if (request.requestedPaymentChannels.isEmpty()) {
            missingErrors += FieldError("requestedPaymentChannels", "REQUIRED", "Select at least one payment channel.")
        }

        val requireHttps = config.environment == EnvironmentMode.PRODUCTION
        if (!request.callbackUrl.isNullOrBlank() &&
            !ZambiaValidators.isValidCallbackUrl(request.callbackUrl!!, requireHttps = requireHttps)
        ) {
            semanticErrors += FieldError(
                "callbackUrl",
                "INVALID_CALLBACK_URL",
                if (requireHttps) {
                    "Callback URL must be a valid HTTPS endpoint."
                } else {
                    "Callback URL must be a valid HTTPS endpoint (or http://localhost in Sandbox)."
                },
            )
        }

        request.settlementBank?.let { bank ->
            if (bank.bankName.isBlank()) {
                missingErrors += FieldError("settlementBank.bankName", "REQUIRED", "Settlement bank name is required.")
            }
            if (bank.accountName.isBlank()) {
                missingErrors += FieldError("settlementBank.accountName", "REQUIRED", "Bank account name is required.")
            }
            if (bank.accountNumber.isBlank()) {
                missingErrors += FieldError("settlementBank.accountNumber", "REQUIRED", "Bank account number is required.")
            }
            if (bank.currency.isNotBlank() && !ZambiaValidators.isSupportedCurrency(bank.currency)) {
                semanticErrors += FieldError(
                    "settlementBank.currency",
                    "UNSUPPORTED_CURRENCY",
                    "Supported settlement currencies are ZMW and USD.",
                )
            }
        }

        val effectiveZraTpin = request.zraSmartInvoice.tpin?.trim().takeUnless { it.isNullOrBlank() }
            ?: request.zraTpin.trim()
        val effectiveBhfId = request.zraSmartInvoice.bhfId.trim()
            .ifBlank { CooperPayConstants.DEFAULT_ZRA_BRANCH_ID }

        if (!ZambiaValidators.isValidZraBranchId(effectiveBhfId)) {
            semanticErrors += FieldError(
                "zraSmartInvoice.bhfId",
                "INVALID_BHF_ID",
                "ZRA Branch ID (bhfId) must be exactly 3 digits (e.g. '000').",
            )
        }
        if (request.zraSmartInvoice.enabled) {
            if (!ZambiaValidators.isValidZraTpin(effectiveZraTpin)) {
                semanticErrors += FieldError(
                    "zraSmartInvoice.tpin",
                    "INVALID_TPIN",
                    "ZRA Smart Invoice TPIN must be exactly 10 digits.",
                )
            } else if (ZambiaValidators.isValidZraTpin(request.zraTpin) && effectiveZraTpin != request.zraTpin.trim()) {
                semanticErrors += FieldError(
                    "zraSmartInvoice.tpin",
                    "TPIN_MISMATCH",
                    "zraSmartInvoice.tpin must match the merchant's zraTpin.",
                )
            }
            if (request.zraSmartInvoice.dvcSrlNo != null && request.zraSmartInvoice.dvcSrlNo!!.trim().length > 100) {
                semanticErrors += FieldError(
                    "zraSmartInvoice.dvcSrlNo",
                    "MAX_LENGTH_EXCEEDED",
                    "ZRA Device Serial Number (dvcSrlNo) must not exceed 100 characters.",
                )
            }
        }

        val normalizedCountryCode = request.countryCode.trim().uppercase()
        val country = SupportedCountriesRegistry.findByCode(normalizedCountryCode)
        if (country == null) {
            semanticErrors += FieldError(
                "countryCode",
                "UNSUPPORTED_COUNTRY",
                "Unsupported country code '${request.countryCode}'. Supported countries: ${SupportedCountriesRegistry.allCountries.joinToString(", ") { "${it.code} (${it.name})" }}.",
            )
        }

        val resolvedMethods = (request.requestedTransactionMethods
            ?: SupportedCountriesRegistry.inferTransactionMethods(request.requestedPaymentChannels)).distinct()
        val resolvedTypes = request.requestedTransactionTypes.distinct()
        val resolvedCurrencies = listOfNotNull(
            request.settlementBank?.currency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            country?.officialCurrency ?: CooperPayConstants.DEFAULT_CURRENCY,
        ).distinct()

        if (country != null) {
            validateAccountCapabilities(
                countryCode = country.code,
                methods = resolvedMethods,
                types = resolvedTypes,
                currencies = resolvedCurrencies,
                missingErrors = missingErrors,
                semanticErrors = semanticErrors,
            )
        }

        throwIfValidationFailed(
            missingErrors = missingErrors,
            semanticErrors = semanticErrors,
            context = "Merchant registration",
        )

        if (repository.existsByZraTpin(request.zraTpin.trim())) {
            throw CooperPayApiException.conflict(
                errorCode = CooperPayErrorCode.DUPLICATE_ZRA_TPIN,
                message = "A Cooper Pay merchant is already registered with ZRA TPIN '${request.zraTpin.trim()}'.",
                fieldErrors = listOf(
                    FieldError("zraTpin", "ALREADY_REGISTERED", "TPIN is already registered on Cooper Pay."),
                ),
            )
        }

        val effectiveZra = ZraSmartInvoiceConfig(
            enabled = request.zraSmartInvoice.enabled,
            tpin = effectiveZraTpin,
            bhfId = effectiveBhfId,
            dvcSrlNo = request.zraSmartInvoice.dvcSrlNo?.trim()?.takeIf { it.isNotEmpty() },
            vatRegistered = request.zraSmartInvoice.vatRegistered,
            vsdcBaseUrl = request.zraSmartInvoice.vsdcBaseUrl?.trim()?.takeIf { it.isNotEmpty() },
        )

        return repository.createMerchantWithDefaultAccount(
            request = request,
            normalizedPhone = normalizedPhone!!,
            effectiveZraConfig = effectiveZra,
            countryCode = country!!.code,
            enabledMethods = resolvedMethods,
            enabledTypes = resolvedTypes,
            enabledCurrencies = resolvedCurrencies,
        )
    }

    fun listMerchants(search: String?): List<MerchantSummaryDto> =
        repository.listMerchants(search)

    fun getMerchant(merchantIdOrCode: String): MerchantOnboardingProfileDto {
        return repository.findMerchantProfile(merchantIdOrCode)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.MERCHANT_NOT_FOUND,
                message = "No Cooper Pay merchant found for identifier '$merchantIdOrCode'.",
            )
    }

    fun createMerchantAccount(
        merchantIdOrCode: String,
        request: CreateMerchantAccountRequest,
    ): MerchantAccountDto {
        val merchant = getMerchant(merchantIdOrCode)
        if (merchant.status == OnboardingStatus.REJECTED || merchant.status == OnboardingStatus.SUSPENDED) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.MERCHANT_NOT_ELIGIBLE,
                message = "Cannot create merchant accounts while merchant status is ${merchant.status}.",
            )
        }

        val missingErrors = mutableListOf<FieldError>()
        val semanticErrors = mutableListOf<FieldError>()

        if (request.accountName.isBlank()) {
            missingErrors += FieldError("accountName", "REQUIRED", "Account name is required.")
        }
        val currency = request.settlementCurrency.trim().uppercase()
        if (currency.isBlank()) {
            missingErrors += FieldError("settlementCurrency", "REQUIRED", "Settlement currency is required.")
        } else if (!ZambiaValidators.isSupportedCurrency(currency)) {
            semanticErrors += FieldError("settlementCurrency", "UNSUPPORTED_CURRENCY", "Supported currencies are ZMW and USD.")
        }
        val bhfId = request.zraBranchId.trim().ifBlank { CooperPayConstants.DEFAULT_ZRA_BRANCH_ID }
        if (!ZambiaValidators.isValidZraBranchId(bhfId)) {
            semanticErrors += FieldError("zraBranchId", "INVALID_BHF_ID", "ZRA Branch ID (bhfId) must be 3 digits (e.g. '000').")
        }
        if (request.zraDeviceSerialNo != null && request.zraDeviceSerialNo!!.trim().length > 100) {
            semanticErrors += FieldError("zraDeviceSerialNo", "MAX_LENGTH_EXCEEDED", "dvcSrlNo must not exceed 100 characters.")
        }
        val requireHttps = config.environment == EnvironmentMode.PRODUCTION
        if (!request.callbackUrl.isNullOrBlank() &&
            !ZambiaValidators.isValidCallbackUrl(request.callbackUrl!!, requireHttps = requireHttps)
        ) {
            semanticErrors += FieldError(
                "callbackUrl",
                "INVALID_CALLBACK_URL",
                "Provide a valid HTTPS callback URL (or http://localhost in Sandbox).",
            )
        }
        if (!request.servicePaymentNotificationsUrl.isNullOrBlank() &&
            !ZambiaValidators.isValidCallbackUrl(request.servicePaymentNotificationsUrl!!, requireHttps = requireHttps)
        ) {
            semanticErrors += FieldError(
                "servicePaymentNotificationsUrl",
                "INVALID_NOTIFICATION_URL",
                "Provide a valid HTTPS Service Payment Notifications URL (or http://localhost in Sandbox).",
            )
        }
        if (!request.ipWhitelist.isNullOrBlank() && !ZambiaValidators.isValidIpWhitelist(request.ipWhitelist!!)) {
            semanticErrors += FieldError(
                "ipWhitelist",
                "INVALID_IP_WHITELIST",
                "Provide comma-separated valid IPv4/IPv6 addresses or CIDRs (e.g. '127.0.0.1, 41.72.99.0/24').",
            )
        }

        val normalizedCountryCode = request.countryCode.trim().uppercase()
        val country = SupportedCountriesRegistry.findByCode(normalizedCountryCode)
        if (country == null) {
            semanticErrors += FieldError(
                "countryCode",
                "UNSUPPORTED_COUNTRY",
                "Unsupported country code '${request.countryCode}'. Supported countries: ${SupportedCountriesRegistry.allCountries.joinToString(", ") { "${it.code} (${it.name})" }}.",
            )
        }

        val enabledMethods = request.enabledTransactionMethods.distinct()
        val enabledTypes = request.enabledTransactionTypes.distinct()
        val enabledCurrencies = (request.enabledCurrencies ?: listOf(currency))
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (country != null) {
            validateAccountCapabilities(
                countryCode = country.code,
                methods = enabledMethods,
                types = enabledTypes,
                currencies = enabledCurrencies,
                missingErrors = missingErrors,
                semanticErrors = semanticErrors,
            )
        }

        throwIfValidationFailed(
            missingErrors = missingErrors,
            semanticErrors = semanticErrors,
            context = "Merchant account creation",
        )

        val merchantApproved = merchant.status == OnboardingStatus.SANDBOX_APPROVED ||
            merchant.status == OnboardingStatus.APPROVED_LIVE

        return repository.createMerchantAccount(
            merchantId = merchant.id,
            accountName = request.accountName.trim(),
            channelType = request.channelType,
            countryCode = country!!.code,
            callbackUrl = request.callbackUrl?.trim()?.takeIf { it.isNotEmpty() },
            servicePaymentNotificationsUrl = request.servicePaymentNotificationsUrl?.trim()?.takeIf { it.isNotEmpty() },
            ipWhitelist = request.ipWhitelist?.trim()?.takeIf { it.isNotEmpty() },
            settlementCurrency = currency,
            enabledTransactionMethods = enabledMethods,
            enabledTransactionTypes = enabledTypes,
            enabledCurrencies = enabledCurrencies,
            zraBranchId = bhfId,
            zraDeviceSerialNo = request.zraDeviceSerialNo?.trim()?.takeIf { it.isNotEmpty() },
            smartInvoiceEnabled = request.smartInvoiceEnabled,
            merchantApproved = merchantApproved,
        )
    }

    fun updateMerchantAccount(
        merchantIdOrCode: String,
        accountIdOrCode: String,
        request: UpdateMerchantAccountRequest,
    ): MerchantAccountDto {
        val merchant = getMerchant(merchantIdOrCode)
        val existing = findAccountOrThrow(merchant, accountIdOrCode)

        val missingErrors = mutableListOf<FieldError>()
        val semanticErrors = mutableListOf<FieldError>()
        val requireHttps = config.environment == EnvironmentMode.PRODUCTION ||
            merchant.status == OnboardingStatus.APPROVED_LIVE

        val nextCountryCode = request.countryCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: existing.countryCode
        val country = SupportedCountriesRegistry.findByCode(nextCountryCode)
        if (country == null) {
            semanticErrors += FieldError(
                "countryCode",
                "UNSUPPORTED_COUNTRY",
                "Unsupported country code '$nextCountryCode'. Supported countries: ${SupportedCountriesRegistry.allCountries.joinToString(", ") { "${it.code} (${it.name})" }}.",
            )
        }

        val nextMethods = (request.enabledTransactionMethods ?: existing.enabledTransactionMethods).distinct()
        val nextTypes = (request.enabledTransactionTypes ?: existing.enabledTransactionTypes).distinct()
        val nextCurrencies = (request.enabledCurrencies ?: existing.enabledCurrencies)
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (country != null) {
            validateAccountCapabilities(
                countryCode = country.code,
                methods = nextMethods,
                types = nextTypes,
                currencies = nextCurrencies,
                missingErrors = missingErrors,
                semanticErrors = semanticErrors,
            )
        }

        val nextCallback = if (request.callbackUrl != null) {
            request.callbackUrl!!.trim().takeIf { it.isNotEmpty() }
        } else {
            existing.callbackUrl
        }
        if (nextCallback != null && !ZambiaValidators.isValidCallbackUrl(nextCallback, requireHttps = requireHttps)) {
            semanticErrors += FieldError(
                "callbackUrl",
                "INVALID_CALLBACK_URL",
                if (requireHttps) {
                    "Callback URL must use https://."
                } else {
                    "Callback URL must use https:// (or http://localhost in Sandbox)."
                },
            )
        }

        val nextServiceNotif = if (request.servicePaymentNotificationsUrl != null) {
            request.servicePaymentNotificationsUrl!!.trim().takeIf { it.isNotEmpty() }
        } else {
            existing.servicePaymentNotificationsUrl
        }
        if (nextServiceNotif != null && !ZambiaValidators.isValidCallbackUrl(nextServiceNotif, requireHttps = requireHttps)) {
            semanticErrors += FieldError(
                "servicePaymentNotificationsUrl",
                "INVALID_NOTIFICATION_URL",
                if (requireHttps) {
                    "Service Payment Notifications URL must use https://."
                } else {
                    "Service Payment Notifications URL must use https:// (or http://localhost in Sandbox)."
                },
            )
        }

        val nextIpWhitelist = if (request.ipWhitelist != null) {
            request.ipWhitelist!!.trim().takeIf { it.isNotEmpty() }
        } else {
            existing.ipWhitelist
        }
        if (nextIpWhitelist != null && !ZambiaValidators.isValidIpWhitelist(nextIpWhitelist)) {
            semanticErrors += FieldError(
                "ipWhitelist",
                "INVALID_IP_WHITELIST",
                "Provide comma-separated valid IPv4/IPv6 addresses or CIDRs (e.g. '127.0.0.1, 41.72.99.0/24').",
            )
        }

        val nextBhfId = request.zraBranchId?.trim()?.takeIf { it.isNotEmpty() } ?: existing.zraBranchId
        if (!ZambiaValidators.isValidZraBranchId(nextBhfId)) {
            semanticErrors += FieldError("zraBranchId", "INVALID_BHF_ID", "ZRA Branch ID (bhfId) must be 3 digits (e.g. '000').")
        }

        val nextDeviceSerial = if (request.zraDeviceSerialNo != null) {
            request.zraDeviceSerialNo!!.trim().takeIf { it.isNotEmpty() }
        } else {
            existing.zraDeviceSerialNo
        }
        if (nextDeviceSerial != null && nextDeviceSerial.length > 100) {
            semanticErrors += FieldError("zraDeviceSerialNo", "MAX_LENGTH_EXCEEDED", "dvcSrlNo must not exceed 100 characters.")
        }

        throwIfValidationFailed(
            missingErrors = missingErrors,
            semanticErrors = semanticErrors,
            context = "Account update",
        )

        val merchantApproved = merchant.status == OnboardingStatus.SANDBOX_APPROVED ||
            merchant.status == OnboardingStatus.APPROVED_LIVE

        return repository.updateMerchantAccount(
            merchantId = merchant.id,
            account = existing,
            countryCode = country!!.code,
            callbackUrl = nextCallback,
            servicePaymentNotificationsUrl = nextServiceNotif,
            ipWhitelist = nextIpWhitelist,
            enabledTransactionMethods = nextMethods,
            enabledTransactionTypes = nextTypes,
            enabledCurrencies = nextCurrencies,
            active = request.active ?: existing.active,
            zraBranchId = nextBhfId,
            zraDeviceSerialNo = nextDeviceSerial,
            smartInvoiceEnabled = request.smartInvoiceEnabled ?: existing.smartInvoiceEnabled,
            merchantApproved = merchantApproved,
        )
    }

    private fun validateAccountCapabilities(
        countryCode: String,
        methods: List<TransactionMethod>,
        types: List<TransactionType>,
        currencies: List<String>,
        missingErrors: MutableList<FieldError>,
        semanticErrors: MutableList<FieldError>,
    ) {
        val country = SupportedCountriesRegistry.findByCode(countryCode) ?: return
        val supportedMethods = country.transactionMethods.map { it.method }.toSet()

        if (methods.isEmpty()) {
            missingErrors += FieldError("enabledTransactionMethods", "REQUIRED", "Enable at least one transaction method (e.g. MOBILE_MONEY or BANK_CARD).")
        } else {
            val unsupported = methods.filterNot { it in supportedMethods }
            if (unsupported.isNotEmpty()) {
                semanticErrors += FieldError(
                    "enabledTransactionMethods",
                    "UNSUPPORTED_TRANSACTION_METHOD",
                    "Method(s) ${unsupported.joinToString(", ")} are not supported in ${country.name} (${country.code}).",
                )
            }
        }

        if (types.isEmpty()) {
            missingErrors += FieldError("enabledTransactionTypes", "REQUIRED", "Enable at least one transaction type (e.g. COLLECTION).")
        } else {
            val unsupportedTypes = types.filterNot { it in country.transactionTypes }
            if (unsupportedTypes.isNotEmpty()) {
                semanticErrors += FieldError(
                    "enabledTransactionTypes",
                    "UNSUPPORTED_TRANSACTION_TYPE",
                    "Transaction type(s) ${unsupportedTypes.joinToString(", ")} are not supported in ${country.name}.",
                )
            }
        }

        if (currencies.isEmpty()) {
            missingErrors += FieldError("enabledCurrencies", "REQUIRED", "Enable at least one currency (e.g. ${country.officialCurrency}).")
        } else {
            val unsupportedCurr = currencies.filterNot { it in country.supportedCurrencies }
            if (unsupportedCurr.isNotEmpty()) {
                semanticErrors += FieldError(
                    "enabledCurrencies",
                    "UNSUPPORTED_CURRENCY",
                    "Currency(ies) ${unsupportedCurr.joinToString(", ")} are not supported in ${country.name}. Supported: ${country.supportedCurrencies.joinToString(", ")}.",
                )
            } else if (methods.isNotEmpty()) {
                val incompatible = currencies.filter { curr ->
                    methods.none { method ->
                        SupportedCountriesRegistry.isCurrencySupportedForMethod(country.code, method, curr)
                    }
                }
                if (incompatible.isNotEmpty()) {
                    semanticErrors += FieldError(
                        "enabledCurrencies",
                        "CURRENCY_METHOD_MISMATCH",
                        "Currency(ies) ${incompatible.joinToString(", ")} are not compatible with enabled methods ${methods.joinToString(", ")} in ${country.name}.",
                    )
                }
            }
        }
    }

    fun submitKycDocument(
        merchantIdOrCode: String,
        request: SubmitKycDocumentRequest,
    ): MerchantOnboardingProfileDto {
        val merchant = getMerchant(merchantIdOrCode)
        val missingErrors = mutableListOf<FieldError>()
        if (request.fileName.isBlank()) {
            missingErrors += FieldError("fileName", "REQUIRED", "Document file name is required.")
        }
        if (request.documentReference.isBlank()) {
            missingErrors += FieldError("documentReference", "REQUIRED", "Document reference or storage URI is required.")
        }
        if (request.mimeType.isBlank()) {
            missingErrors += FieldError("mimeType", "REQUIRED", "MIME type is required (e.g. application/pdf).")
        }
        if (missingErrors.isNotEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "KYC document submission is missing required parameter(s).",
                fieldErrors = missingErrors,
            )
        }

        return repository.upsertKycDocumentAndRefreshStatus(merchant.id, request)
    }

    fun reviewMerchant(
        merchantIdOrCode: String,
        request: ComplianceReviewRequest,
    ): ComplianceReviewResponse {
        val merchant = getMerchant(merchantIdOrCode)
        if (request.reviewerName.isBlank()) {
            throw CooperPayApiException.missingParameters(
                message = "Compliance reviewerName is required.",
                fieldErrors = listOf(FieldError("reviewerName", "REQUIRED", "Reviewer name is required.")),
            )
        }

        if (request.decision == OnboardingStatus.APPROVED_LIVE) {
            val mandatoryTypes = ZambiaValidators.requiredDocumentsFor(
                businessType = merchant.businessType,
                smartInvoiceEnabled = merchant.zraSmartInvoice.enabled,
            ).filter { it.mandatory }.map { it.documentType }

            val existingDocs = merchant.documents.associate { it.documentType to it.status }.toMutableMap()
            for (decision in request.documentDecisions) {
                if (existingDocs.containsKey(decision.documentType)) {
                    existingDocs[decision.documentType] = decision.status
                }
            }

            val unapprovedMandatory = mandatoryTypes.filter { type ->
                existingDocs[type] != DocumentReviewStatus.APPROVED
            }
            if (unapprovedMandatory.isNotEmpty()) {
                throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.INCOMPLETE_KYC_FOR_PRODUCTION,
                    message = "Cannot approve merchant for Production (APPROVED_LIVE) until all mandatory Zambian KYC documents are submitted and approved.",
                    fieldErrors = unapprovedMandatory.map { docType ->
                        FieldError(
                            field = "documents.${docType.name}",
                            code = "NOT_APPROVED",
                            message = "Mandatory KYC document ${docType.name} must be submitted and APPROVED before live activation.",
                        )
                    },
                )
            }

            val invalidProdCallbacks = merchant.accounts.filter { acc ->
                !acc.callbackUrl.isNullOrBlank() &&
                    !ZambiaValidators.isValidCallbackUrl(acc.callbackUrl!!, requireHttps = true)
            }
            if (invalidProdCallbacks.isNotEmpty()) {
                throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.HTTPS_CALLBACK_REQUIRED_FOR_PRODUCTION,
                    message = "All configured merchant account callback URLs must use HTTPS before Production approval.",
                    fieldErrors = invalidProdCallbacks.map { acc ->
                        FieldError(
                            field = "accounts.${acc.accountCode}.callbackUrl",
                            code = "HTTPS_REQUIRED",
                            message = "Account '${acc.accountName}' callbackUrl must use https:// for Production.",
                        )
                    },
                )
            }
        }

        val (updatedProfile, provisioned) = repository.applyComplianceReview(
            merchantId = merchant.id,
            reviewerName = request.reviewerName.trim(),
            decision = request.decision,
            notes = request.notes,
            documentDecisions = request.documentDecisions,
            autoProvisionCredentials = request.autoProvisionCredentials,
        )

        return ComplianceReviewResponse(
            merchant = updatedProfile,
            provisionedCredentials = provisioned,
        )
    }

    fun getAccountCredentials(
        merchantIdOrCode: String,
        accountIdOrCode: String,
    ): AccountCredentialsResponse {
        val merchant = getMerchant(merchantIdOrCode)
        val account = findAccountOrThrow(merchant, accountIdOrCode)
        return AccountCredentialsResponse(
            merchantId = merchant.id,
            merchantCode = merchant.merchantCode,
            accountId = account.id,
            accountCode = account.accountCode,
            accountName = account.accountName,
            credentials = merchant.credentials.filter { it.accountId == account.id },
        )
    }

    /**
     * Dashboard Scenario 1 — Generate Secret Key:
     * Generates only a new secret-key while keeping public-key and signing-key unchanged.
     */
    fun generateSecretKeyOnly(
        merchantIdOrCode: String,
        accountIdOrCode: String,
        request: GenerateSecretKeyRequest,
    ): RegeneratedSecretKeyResponse {
        val merchant = getMerchant(merchantIdOrCode)
        val account = findAccountOrThrow(merchant, accountIdOrCode)
        requireEnvironmentEligibility(merchant, request.environment)

        return repository.generateSecretKeyOnly(
            merchantId = merchant.id,
            account = account,
            environment = request.environment,
        )
    }

    /**
     * Dashboard Scenario 2 — Generate New Keys:
     * Generates a fresh set of public-key, signing-key, and secret-key, revoking prior keys.
     */
    fun generateNewKeySet(
        merchantIdOrCode: String,
        accountIdOrCode: String,
        request: GenerateNewKeysRequest,
    ): RegeneratedKeySetResponse {
        val merchant = getMerchant(merchantIdOrCode)
        val account = findAccountOrThrow(merchant, accountIdOrCode)
        requireEnvironmentEligibility(merchant, request.environment)

        return repository.generateNewKeySet(
            merchantId = merchant.id,
            account = account,
            environment = request.environment,
            label = request.label,
        )
    }

    fun provisionCredentials(
        merchantIdOrCode: String,
        request: ProvisionCredentialsRequest,
    ): ProvisionedCredentialDto {
        val merchant = getMerchant(merchantIdOrCode)
        if (request.accountId.isBlank()) {
            throw CooperPayApiException.missingParameters(
                message = "accountId is required to provision API credentials.",
                fieldErrors = listOf(FieldError("accountId", "REQUIRED", "Provide a valid account UUID or accountCode.")),
            )
        }

        val account = findAccountOrThrow(merchant, request.accountId)
        requireEnvironmentEligibility(merchant, request.environment)

        return repository.provisionCredential(
            merchantId = merchant.id,
            account = account,
            environment = request.environment,
            label = request.label,
            rotateExisting = request.rotateExisting,
        )
    }

    private fun findAccountOrThrow(
        merchant: MerchantOnboardingProfileDto,
        accountIdOrCode: String,
    ): MerchantAccountDto = merchant.accounts.firstOrNull {
        it.id == accountIdOrCode || it.accountCode == accountIdOrCode
    } ?: throw CooperPayApiException.notFound(
        errorCode = CooperPayErrorCode.MERCHANT_ACCOUNT_NOT_FOUND,
        message = "Merchant account '$accountIdOrCode' was not found under merchant '${merchant.merchantCode}'.",
    )

    private fun requireEnvironmentEligibility(
        merchant: MerchantOnboardingProfileDto,
        environment: EnvironmentMode,
    ) {
        when (environment) {
            EnvironmentMode.SANDBOX -> {
                if (merchant.status != OnboardingStatus.SANDBOX_APPROVED &&
                    merchant.status != OnboardingStatus.APPROVED_LIVE
                ) {
                    throw CooperPayApiException.forbidden(
                        errorCode = CooperPayErrorCode.SANDBOX_APPROVAL_REQUIRED,
                        message = "Cooper Pay compliance approval (SANDBOX_APPROVED or APPROVED_LIVE) is required before managing Sandbox credentials.",
                    )
                }
            }
            EnvironmentMode.PRODUCTION -> {
                if (merchant.status != OnboardingStatus.APPROVED_LIVE) {
                    throw CooperPayApiException.forbidden(
                        errorCode = CooperPayErrorCode.PRODUCTION_APPROVAL_REQUIRED,
                        message = "Full Cooper Pay KYC/compliance approval (APPROVED_LIVE) is required before managing Production credentials.",
                    )
                }
            }
        }
    }

    private fun throwIfValidationFailed(
        missingErrors: List<FieldError>,
        semanticErrors: List<FieldError>,
        context: String,
    ) {
        if (missingErrors.isNotEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "$context failed: missing required parameter(s).",
                fieldErrors = missingErrors + semanticErrors,
            )
        }
        if (semanticErrors.isNotEmpty()) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = "$context failed: all required parameters were provided, but one or more values are invalid.",
                fieldErrors = semanticErrors,
            )
        }
    }
}
