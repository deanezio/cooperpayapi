package com.cooperpay.gateway.registration

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.ApiCredentialSummaryDto
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.DocumentDecision
import com.cooperpay.shared.DocumentReviewStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.KycDocumentDto
import com.cooperpay.shared.KycDocumentType
import com.cooperpay.shared.MerchantAccountDto
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.MerchantSummaryDto
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.PaymentChannel
import com.cooperpay.shared.ProvisionedCredentialDto
import com.cooperpay.shared.RegeneratedKeySetResponse
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.SettlementBankDetails
import com.cooperpay.shared.SubmitKycDocumentRequest
import com.cooperpay.shared.SupportedCountriesRegistry
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import com.cooperpay.shared.ZambiaValidators
import com.cooperpay.shared.ZraSmartInvoiceConfig
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

class MerchantRepository(private val db: DatabaseFactory) {

    fun existsByZraTpin(tpin: String): Boolean = db.withConnection { conn ->
        conn.prepareStatement("SELECT 1 FROM merchants WHERE zra_tpin = ?").use { ps ->
            ps.setString(1, tpin)
            ps.executeQuery().use { rs -> rs.next() }
        }
    }

    fun createMerchantWithDefaultAccount(
        request: MerchantRegistrationRequest,
        normalizedPhone: String,
        effectiveZraConfig: ZraSmartInvoiceConfig,
        countryCode: String,
        enabledMethods: List<TransactionMethod>,
        enabledTypes: List<TransactionType>,
        enabledCurrencies: List<String>,
    ): MerchantOnboardingProfileDto {
        val now = Instant.now().toString()
        val merchantId = UUID.randomUUID().toString()
        val merchantCode = ApiKeyGenerator.generateMerchantCode()
        val accountId = UUID.randomUUID().toString()
        val accountCode = ApiKeyGenerator.generateAccountCode()
        val accountName = request.defaultAccountName?.trim().takeUnless { it.isNullOrBlank() }
            ?: "${request.tradingName?.trim().takeUnless { it.isNullOrBlank() } ?: request.businessName.trim()} Primary"

        val channelsJson = CooperPayJson.encodeToString(request.requestedPaymentChannels)
        val bankJson = request.settlementBank?.let { CooperPayJson.encodeToString(it) }
        val methodsJson = CooperPayJson.encodeToString(enabledMethods)
        val typesJson = CooperPayJson.encodeToString(enabledTypes)
        val currenciesJson = CooperPayJson.encodeToString(enabledCurrencies)

        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO merchants (
                    id, merchant_code, business_name, trading_name, business_type,
                    pacra_registration_number, zra_tpin, contact_full_name, contact_email, contact_phone,
                    physical_address, province, district, website_url, onboarding_status,
                    compliance_notes, requested_payment_channels, settlement_bank_json,
                    zra_smart_invoice_enabled, zra_bhf_id, zra_dvc_srl_no, zra_vat_registered,
                    zra_vsdc_base_url, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, merchantId)
                ps.setString(2, merchantCode)
                ps.setString(3, request.businessName.trim())
                ps.setString(4, request.tradingName?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(5, request.businessType.name)
                ps.setString(6, request.pacraRegistrationNumber?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(7, request.zraTpin.trim())
                ps.setString(8, request.contactFullName.trim())
                ps.setString(9, request.contactEmail.trim().lowercase())
                ps.setString(10, normalizedPhone)
                ps.setString(11, request.physicalAddress.trim())
                ps.setString(12, request.province.trim())
                ps.setString(13, request.district.trim())
                ps.setString(14, request.websiteUrl?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(15, OnboardingStatus.PENDING_DOCUMENTS.name)
                ps.setString(16, "Registration received. Submit required Zambian KYC documents via API or email ${CooperPayConstants.COMPLIANCE_EMAIL}.")
                ps.setString(17, channelsJson)
                ps.setString(18, bankJson)
                ps.setBoolean(19, effectiveZraConfig.enabled)
                ps.setString(20, effectiveZraConfig.bhfId)
                ps.setString(21, effectiveZraConfig.dvcSrlNo)
                ps.setBoolean(22, effectiveZraConfig.vatRegistered)
                ps.setString(23, effectiveZraConfig.vsdcBaseUrl)
                ps.setString(24, now)
                ps.setString(25, now)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO merchant_accounts (
                    id, merchant_id, account_code, account_name, channel_type, country_code, callback_url,
                    settlement_currency, enabled_transaction_methods, enabled_transaction_types, enabled_currencies,
                    zra_branch_id, zra_device_serial_no, smart_invoice_enabled,
                    is_active, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, merchantId)
                ps.setString(3, accountCode)
                ps.setString(4, accountName)
                ps.setString(5, request.defaultChannelType.name)
                ps.setString(6, countryCode)
                ps.setString(7, request.callbackUrl?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(8, enabledCurrencies.first())
                ps.setString(9, methodsJson)
                ps.setString(10, typesJson)
                ps.setString(11, currenciesJson)
                ps.setString(12, effectiveZraConfig.bhfId)
                ps.setString(13, effectiveZraConfig.dvcSrlNo)
                ps.setBoolean(14, effectiveZraConfig.enabled)
                ps.setBoolean(15, true)
                ps.setString(16, now)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = request.contactEmail.trim().lowercase(),
                action = "MERCHANT_REGISTERED",
                details = "Registered ${request.businessName.trim()} (TPIN=${request.zraTpin.trim()}, defaultAccount=$accountCode)",
                timestamp = now,
            )
        }

        return findMerchantProfile(merchantId)
            ?: error("Failed to load newly created merchant profile $merchantId")
    }

    fun findMerchantProfile(merchantIdOrCode: String): MerchantOnboardingProfileDto? =
        db.withConnection { conn -> loadMerchantProfile(conn, merchantIdOrCode) }

    fun listMerchants(search: String?): List<MerchantSummaryDto> = db.withConnection { conn ->
        val term = search?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val sql = buildString {
            append(
                """
                SELECT
                    m.id, m.merchant_code, m.business_name, m.trading_name, m.business_type,
                    m.zra_tpin, m.contact_full_name, m.contact_email, m.contact_phone,
                    m.email_verified, m.onboarding_status, m.zra_smart_invoice_enabled, m.created_at,
                    (SELECT COUNT(*) FROM merchant_accounts a WHERE a.merchant_id = m.id) AS account_count
                FROM merchants m
                """.trimIndent(),
            )
            if (term != null) {
                append(
                    """
                    WHERE LOWER(m.business_name) LIKE ?
                       OR LOWER(COALESCE(m.trading_name, '')) LIKE ?
                       OR LOWER(m.merchant_code) LIKE ?
                       OR LOWER(m.contact_email) LIKE ?
                       OR m.zra_tpin LIKE ?
                    """.trimIndent().prependIndent(" "),
                )
            }
            append(" ORDER BY m.created_at DESC")
        }

        conn.prepareStatement(sql).use { ps ->
            if (term != null) {
                val pattern = "%$term%"
                ps.setString(1, pattern)
                ps.setString(2, pattern)
                ps.setString(3, pattern)
                ps.setString(4, pattern)
                ps.setString(5, pattern)
            }
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            MerchantSummaryDto(
                                id = rs.getString("id"),
                                merchantCode = rs.getString("merchant_code"),
                                businessName = rs.getString("business_name"),
                                tradingName = rs.getString("trading_name"),
                                businessType = BusinessType.valueOf(rs.getString("business_type")),
                                zraTpin = rs.getString("zra_tpin"),
                                contactFullName = rs.getString("contact_full_name"),
                                contactEmail = rs.getString("contact_email"),
                                contactPhone = rs.getString("contact_phone"),
                                emailVerified = rs.getBoolean("email_verified"),
                                status = OnboardingStatus.valueOf(rs.getString("onboarding_status")),
                                smartInvoiceEnabled = rs.getBoolean("zra_smart_invoice_enabled"),
                                accountCount = rs.getInt("account_count"),
                                createdAt = rs.getString("created_at"),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun createMerchantAccount(
        merchantId: String,
        accountName: String,
        channelType: MerchantChannelType,
        countryCode: String,
        callbackUrl: String?,
        servicePaymentNotificationsUrl: String?,
        ipWhitelist: String?,
        settlementCurrency: String,
        enabledTransactionMethods: List<TransactionMethod>,
        enabledTransactionTypes: List<TransactionType>,
        enabledCurrencies: List<String>,
        zraBranchId: String,
        zraDeviceSerialNo: String?,
        smartInvoiceEnabled: Boolean,
        merchantApproved: Boolean,
    ): MerchantAccountDto {
        val now = Instant.now().toString()
        val accountId = UUID.randomUUID().toString()
        val accountCode = ApiKeyGenerator.generateAccountCode()
        val methodsJson = CooperPayJson.encodeToString(enabledTransactionMethods)
        val typesJson = CooperPayJson.encodeToString(enabledTransactionTypes)
        val currenciesJson = CooperPayJson.encodeToString(enabledCurrencies)

        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO merchant_accounts (
                    id, merchant_id, account_code, account_name, channel_type, country_code, callback_url,
                    service_payment_notifications_url, ip_whitelist,
                    settlement_currency, enabled_transaction_methods, enabled_transaction_types, enabled_currencies,
                    zra_branch_id, zra_device_serial_no, smart_invoice_enabled,
                    is_active, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, merchantId)
                ps.setString(3, accountCode)
                ps.setString(4, accountName)
                ps.setString(5, channelType.name)
                ps.setString(6, countryCode)
                ps.setString(7, callbackUrl)
                ps.setString(8, servicePaymentNotificationsUrl)
                ps.setString(9, ipWhitelist)
                ps.setString(10, settlementCurrency)
                ps.setString(11, methodsJson)
                ps.setString(12, typesJson)
                ps.setString(13, currenciesJson)
                ps.setString(14, zraBranchId)
                ps.setString(15, zraDeviceSerialNo)
                ps.setBoolean(16, smartInvoiceEnabled)
                ps.setBoolean(17, true)
                ps.setString(18, now)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = "merchant",
                action = "MERCHANT_ACCOUNT_CREATED",
                details = "Created account $accountCode ($accountName, country=$countryCode, methods=$enabledTransactionMethods, currencies=$enabledCurrencies, bhfId=$zraBranchId)",
                timestamp = now,
            )
        }

        return MerchantAccountDto(
            id = accountId,
            merchantId = merchantId,
            accountCode = accountCode,
            accountName = accountName,
            channelType = channelType,
            countryCode = countryCode,
            callbackUrl = callbackUrl,
            servicePaymentNotificationsUrl = servicePaymentNotificationsUrl,
            ipWhitelist = ipWhitelist,
            settlementCurrency = settlementCurrency,
            enabledTransactionMethods = enabledTransactionMethods,
            enabledTransactionTypes = enabledTransactionTypes,
            enabledCurrencies = enabledCurrencies,
            zraBranchId = zraBranchId,
            zraDeviceSerialNo = zraDeviceSerialNo,
            smartInvoiceEnabled = smartInvoiceEnabled,
            active = true,
            approved = merchantApproved,
            createdAt = now,
        )
    }

    fun updateMerchantAccount(
        merchantId: String,
        account: MerchantAccountDto,
        countryCode: String,
        callbackUrl: String?,
        servicePaymentNotificationsUrl: String?,
        ipWhitelist: String?,
        enabledTransactionMethods: List<TransactionMethod>,
        enabledTransactionTypes: List<TransactionType>,
        enabledCurrencies: List<String>,
        active: Boolean,
        zraBranchId: String,
        zraDeviceSerialNo: String?,
        smartInvoiceEnabled: Boolean,
        merchantApproved: Boolean,
    ): MerchantAccountDto {
        val now = Instant.now().toString()
        val methodsJson = CooperPayJson.encodeToString(enabledTransactionMethods)
        val typesJson = CooperPayJson.encodeToString(enabledTransactionTypes)
        val currenciesJson = CooperPayJson.encodeToString(enabledCurrencies)

        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE merchant_accounts
                SET country_code = ?, callback_url = ?, service_payment_notifications_url = ?, ip_whitelist = ?,
                    enabled_transaction_methods = ?, enabled_transaction_types = ?, enabled_currencies = ?,
                    is_active = ?, zra_branch_id = ?, zra_device_serial_no = ?, smart_invoice_enabled = ?
                WHERE id = ? AND merchant_id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, countryCode)
                ps.setString(2, callbackUrl)
                ps.setString(3, servicePaymentNotificationsUrl)
                ps.setString(4, ipWhitelist)
                ps.setString(5, methodsJson)
                ps.setString(6, typesJson)
                ps.setString(7, currenciesJson)
                ps.setBoolean(8, active)
                ps.setString(9, zraBranchId)
                ps.setString(10, zraDeviceSerialNo)
                ps.setBoolean(11, smartInvoiceEnabled)
                ps.setString(12, account.id)
                ps.setString(13, merchantId)
                ps.executeUpdate()
            }

            conn.prepareStatement("UPDATE merchants SET updated_at = ? WHERE id = ?").use { ps ->
                ps.setString(1, now)
                ps.setString(2, merchantId)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = "merchant-dashboard:${account.accountCode}",
                action = "MERCHANT_ACCOUNT_UPDATED",
                details = "Updated account ${account.accountCode} (country=$countryCode, methods=$enabledTransactionMethods, currencies=$enabledCurrencies, active=$active)",
                timestamp = now,
            )
        }

        return account.copy(
            countryCode = countryCode,
            callbackUrl = callbackUrl,
            servicePaymentNotificationsUrl = servicePaymentNotificationsUrl,
            ipWhitelist = ipWhitelist,
            enabledTransactionMethods = enabledTransactionMethods,
            enabledTransactionTypes = enabledTransactionTypes,
            enabledCurrencies = enabledCurrencies,
            active = active,
            approved = merchantApproved,
            zraBranchId = zraBranchId,
            zraDeviceSerialNo = zraDeviceSerialNo,
            smartInvoiceEnabled = smartInvoiceEnabled,
        )
    }

    fun upsertKycDocumentAndRefreshStatus(
        merchantId: String,
        request: SubmitKycDocumentRequest,
    ): MerchantOnboardingProfileDto {
        val now = Instant.now().toString()

        return db.inTransaction { conn ->
            val existingId = conn.prepareStatement(
                "SELECT id FROM kyc_documents WHERE merchant_id = ? AND document_type = ?",
            ).use { ps ->
                ps.setString(1, merchantId)
                ps.setString(2, request.documentType.name)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getString("id") else null }
            }

            if (existingId != null) {
                conn.prepareStatement(
                    """
                    UPDATE kyc_documents
                    SET file_name = ?, document_reference = ?, mime_type = ?, sha256_checksum = ?,
                        review_status = ?, notes = ?, uploaded_at = ?, reviewed_at = NULL, reviewed_by = NULL
                    WHERE id = ?
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, request.fileName.trim())
                    ps.setString(2, request.documentReference.trim())
                    ps.setString(3, request.mimeType.trim())
                    ps.setString(4, request.sha256Checksum?.trim()?.takeIf { it.isNotEmpty() })
                    ps.setString(5, DocumentReviewStatus.SUBMITTED.name)
                    ps.setString(6, request.notes?.trim()?.takeIf { it.isNotEmpty() })
                    ps.setString(7, now)
                    ps.setString(8, existingId)
                    ps.executeUpdate()
                }
            } else {
                conn.prepareStatement(
                    """
                    INSERT INTO kyc_documents (
                        id, merchant_id, document_type, file_name, document_reference,
                        mime_type, sha256_checksum, review_status, notes, uploaded_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, UUID.randomUUID().toString())
                    ps.setString(2, merchantId)
                    ps.setString(3, request.documentType.name)
                    ps.setString(4, request.fileName.trim())
                    ps.setString(5, request.documentReference.trim())
                    ps.setString(6, request.mimeType.trim())
                    ps.setString(7, request.sha256Checksum?.trim()?.takeIf { it.isNotEmpty() })
                    ps.setString(8, DocumentReviewStatus.SUBMITTED.name)
                    ps.setString(9, request.notes?.trim()?.takeIf { it.isNotEmpty() })
                    ps.setString(10, now)
                    ps.executeUpdate()
                }
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = "merchant",
                action = "KYC_DOCUMENT_SUBMITTED",
                details = "Submitted ${request.documentType.name} (${request.fileName.trim()})",
                timestamp = now,
            )

            val profile = loadMerchantProfile(conn, merchantId)
                ?: error("Merchant $merchantId disappeared during transaction")

            val shouldTransitionToReview =
                profile.missingRequiredDocuments.isEmpty() &&
                    (profile.status == OnboardingStatus.PENDING_DOCUMENTS || profile.status == OnboardingStatus.REJECTED)

            if (shouldTransitionToReview) {
                conn.prepareStatement(
                    "UPDATE merchants SET onboarding_status = ?, compliance_notes = ?, updated_at = ? WHERE id = ?",
                ).use { ps ->
                    ps.setString(1, OnboardingStatus.UNDER_REVIEW.name)
                    ps.setString(2, "All required Zambian KYC documents received. Queued for Cooper Pay compliance due-diligence.")
                    ps.setString(3, now)
                    ps.setString(4, merchantId)
                    ps.executeUpdate()
                }

                insertAuditLog(
                    conn = conn,
                    merchantId = merchantId,
                    actor = "system",
                    action = "STATUS_TRANSITIONED_UNDER_REVIEW",
                    details = "All mandatory KYC documents submitted",
                    timestamp = now,
                )
            } else {
                conn.prepareStatement("UPDATE merchants SET updated_at = ? WHERE id = ?").use { ps ->
                    ps.setString(1, now)
                    ps.setString(2, merchantId)
                    ps.executeUpdate()
                }
            }

            loadMerchantProfile(conn, merchantId)!!
        }
    }

    fun applyComplianceReview(
        merchantId: String,
        reviewerName: String,
        decision: OnboardingStatus,
        notes: String?,
        documentDecisions: List<DocumentDecision>,
        autoProvisionCredentials: Boolean,
    ): Pair<MerchantOnboardingProfileDto, List<ProvisionedCredentialDto>> {
        val now = Instant.now().toString()
        val newlyProvisioned = mutableListOf<ProvisionedCredentialDto>()

        val updatedProfile = db.inTransaction { conn ->
            for (docDecision in documentDecisions) {
                conn.prepareStatement(
                    """
                    UPDATE kyc_documents
                    SET review_status = ?, notes = COALESCE(?, notes), reviewed_at = ?, reviewed_by = ?
                    WHERE merchant_id = ? AND document_type = ?
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, docDecision.status.name)
                    ps.setString(2, docDecision.notes?.trim()?.takeIf { it.isNotEmpty() })
                    ps.setString(3, now)
                    ps.setString(4, reviewerName)
                    ps.setString(5, merchantId)
                    ps.setString(6, docDecision.documentType.name)
                    ps.executeUpdate()
                }
            }

            conn.prepareStatement(
                "UPDATE merchants SET onboarding_status = ?, compliance_notes = ?, updated_at = ? WHERE id = ?",
            ).use { ps ->
                ps.setString(1, decision.name)
                ps.setString(2, notes?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(3, now)
                ps.setString(4, merchantId)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = reviewerName,
                action = "COMPLIANCE_REVIEW_${decision.name}",
                details = notes ?: "Compliance decision updated to ${decision.name}",
                timestamp = now,
            )

            if (autoProvisionCredentials) {
                val targetEnv = when (decision) {
                    OnboardingStatus.SANDBOX_APPROVED -> EnvironmentMode.SANDBOX
                    OnboardingStatus.APPROVED_LIVE -> EnvironmentMode.PRODUCTION
                    else -> null
                }
                if (targetEnv != null) {
                    val accounts = loadAccounts(conn, merchantId, merchantApproved = true).filter { it.active }
                    val existingCreds = loadCredentials(conn, merchantId)
                    for (account in accounts) {
                        val hasActive = existingCreds.any {
                            it.accountId == account.id &&
                                it.environment == targetEnv &&
                                it.status == CredentialStatus.ACTIVE
                        }
                        if (!hasActive) {
                            newlyProvisioned += insertCredential(
                                conn = conn,
                                merchantId = merchantId,
                                account = account,
                                environment = targetEnv,
                                label = "Default ${targetEnv.name} key",
                                rotateExisting = false,
                                exposeSecretKey = false,
                                actor = reviewerName,
                                now = now,
                            )
                        }
                    }
                }
            }

            loadMerchantProfile(conn, merchantId)!!
        }

        return updatedProfile to newlyProvisioned
    }

    fun provisionCredential(
        merchantId: String,
        account: MerchantAccountDto,
        environment: EnvironmentMode,
        label: String?,
        rotateExisting: Boolean,
    ): ProvisionedCredentialDto {
        val now = Instant.now().toString()
        return db.inTransaction { conn ->
            insertCredential(
                conn = conn,
                merchantId = merchantId,
                account = account,
                environment = environment,
                label = label?.trim()?.takeIf { it.isNotEmpty() } ?: "${environment.name} API Key",
                rotateExisting = rotateExisting,
                exposeSecretKey = true,
                actor = "merchant",
                now = now,
            )
        }
    }

    /**
     * Scenario 1 ("Generate Secret Key"): Generates ONLY a new secret-key while keeping
     * public-key and signing-key unchanged. If no active key set exists yet for this account
     * and environment, initializes all 3 keys and returns the plaintext secretKey once.
     */
    fun generateSecretKeyOnly(
        merchantId: String,
        account: MerchantAccountDto,
        environment: EnvironmentMode,
    ): RegeneratedSecretKeyResponse {
        val now = Instant.now().toString()
        val baseUrl = baseUrlFor(environment)

        return db.inTransaction { conn ->
            val activeCred = conn.prepareStatement(
                """
                SELECT id, public_key, signing_key
                FROM api_credentials
                WHERE account_id = ? AND environment = ? AND status = ?
                ORDER BY created_at DESC
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, account.id)
                ps.setString(2, environment.name)
                ps.setString(3, CredentialStatus.ACTIVE.name)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) {
                        null
                    } else {
                        Triple(
                            rs.getString("id"),
                            rs.getString("public_key"),
                            rs.getString("signing_key"),
                        )
                    }
                }
            }

            if (activeCred == null) {
                val created = insertCredential(
                    conn = conn,
                    merchantId = merchantId,
                    account = account,
                    environment = environment,
                    label = "Default ${environment.name} key",
                    rotateExisting = false,
                    exposeSecretKey = true,
                    actor = "merchant-dashboard:${account.accountCode}",
                    now = now,
                )
                return@inTransaction RegeneratedSecretKeyResponse(
                    credentialId = created.id,
                    accountId = account.id,
                    accountCode = account.accountCode,
                    environment = environment,
                    baseUrl = baseUrl,
                    publicKey = created.publicKey,
                    signingKey = created.signingKey,
                    secretKey = created.secretKey!!,
                    rotatedAt = now,
                )
            }

            val (credId, publicKey, signingKey) = activeCred
            val newSecretKey = ApiKeyGenerator.generateSecretKey(environment)
            val newSecretHash = ApiKeyGenerator.hashSecretKey(newSecretKey)

            conn.prepareStatement(
                """
                UPDATE api_credentials
                SET secret_key_hash = ?, secret_rotated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, newSecretHash)
                ps.setString(2, now)
                ps.setString(3, credId)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = merchantId,
                actor = "merchant-dashboard:${account.accountCode}",
                action = "SECRET_KEY_GENERATED",
                details = "Generated new secret-key for account ${account.accountCode} ($environment); public-key $publicKey and signing-key kept unchanged",
                timestamp = now,
            )

            RegeneratedSecretKeyResponse(
                credentialId = credId,
                accountId = account.id,
                accountCode = account.accountCode,
                environment = environment,
                baseUrl = baseUrl,
                publicKey = publicKey,
                signingKey = signingKey,
                secretKey = newSecretKey,
                rotatedAt = now,
            )
        }
    }

    /**
     * Scenario 2 ("Generate New Keys"): Revokes any active key set for the account + environment
     * and generates a brand-new set of public-key, signing-key, and secret-key.
     */
    fun generateNewKeySet(
        merchantId: String,
        account: MerchantAccountDto,
        environment: EnvironmentMode,
        label: String?,
    ): RegeneratedKeySetResponse {
        val now = Instant.now().toString()
        val baseUrl = baseUrlFor(environment)

        return db.inTransaction { conn ->
            val previousPublicKey = conn.prepareStatement(
                """
                SELECT public_key
                FROM api_credentials
                WHERE account_id = ? AND environment = ? AND status = ?
                ORDER BY created_at DESC
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, account.id)
                ps.setString(2, environment.name)
                ps.setString(3, CredentialStatus.ACTIVE.name)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getString("public_key") else null }
            }

            val created = insertCredential(
                conn = conn,
                merchantId = merchantId,
                account = account,
                environment = environment,
                label = label?.trim()?.takeIf { it.isNotEmpty() } ?: "${environment.name} Key Set",
                rotateExisting = true,
                exposeSecretKey = true,
                actor = "merchant-dashboard:${account.accountCode}",
                now = now,
            )

            RegeneratedKeySetResponse(
                credentialId = created.id,
                accountId = account.id,
                accountCode = account.accountCode,
                environment = environment,
                baseUrl = baseUrl,
                publicKey = created.publicKey,
                signingKey = created.signingKey,
                secretKey = created.secretKey!!,
                revokedPublicKey = previousPublicKey,
                createdAt = now,
            )
        }
    }

    private fun insertCredential(
        conn: Connection,
        merchantId: String,
        account: MerchantAccountDto,
        environment: EnvironmentMode,
        label: String?,
        rotateExisting: Boolean,
        exposeSecretKey: Boolean,
        actor: String,
        now: String,
    ): ProvisionedCredentialDto {
        if (rotateExisting) {
            conn.prepareStatement(
                """
                UPDATE api_credentials
                SET status = ?, revoked_at = ?
                WHERE account_id = ? AND environment = ? AND status = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, CredentialStatus.REVOKED.name)
                ps.setString(2, now)
                ps.setString(3, account.id)
                ps.setString(4, environment.name)
                ps.setString(5, CredentialStatus.ACTIVE.name)
                ps.executeUpdate()
            }
        }

        val credentialId = UUID.randomUUID().toString()
        val keySet = ApiKeyGenerator.generateCredentialSet(environment)
        val secretHash = ApiKeyGenerator.hashSecretKey(keySet.secretKey)

        conn.prepareStatement(
            """
            INSERT INTO api_credentials (
                id, merchant_id, account_id, environment, public_key, signing_key, secret_key_hash,
                label, status, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, credentialId)
            ps.setString(2, merchantId)
            ps.setString(3, account.id)
            ps.setString(4, environment.name)
            ps.setString(5, keySet.publicKey)
            ps.setString(6, keySet.signingKey)
            ps.setString(7, secretHash)
            ps.setString(8, label)
            ps.setString(9, CredentialStatus.ACTIVE.name)
            ps.setString(10, now)
            ps.executeUpdate()
        }

        insertAuditLog(
            conn = conn,
            merchantId = merchantId,
            actor = actor,
            action = if (rotateExisting) "ALL_CREDENTIALS_REGENERATED" else "API_CREDENTIALS_PROVISIONED",
            details = "Provisioned ${environment.name} credentials ${keySet.publicKey} (with signingKey) for account ${account.accountCode} (rotate=$rotateExisting, secretExposed=$exposeSecretKey)",
            timestamp = now,
        )

        val baseUrl = baseUrlFor(environment)

        return ProvisionedCredentialDto(
            id = credentialId,
            accountId = account.id,
            accountCode = account.accountCode,
            environment = environment,
            baseUrl = baseUrl,
            publicKey = keySet.publicKey,
            signingKey = keySet.signingKey,
            secretKey = if (exposeSecretKey) keySet.secretKey else null,
            label = label,
            createdAt = now,
            securityNotice = if (exposeSecretKey) {
                "Store your secretKey securely. It will not be shown again."
            } else {
                "Public key and signing key are visible in plain text. The secret key was strongly hashed and is never revealed to Cooper Pay admins — use Generate Secret Key from your Merchant Dashboard to view and store a new secret key."
            },
        )
    }

    private fun baseUrlFor(environment: EnvironmentMode): String = when (environment) {
        EnvironmentMode.SANDBOX -> CooperPayConstants.SANDBOX_BASE_URL
        EnvironmentMode.PRODUCTION -> CooperPayConstants.PRODUCTION_BASE_URL
    }

    private fun loadMerchantProfile(conn: Connection, merchantIdOrCode: String): MerchantOnboardingProfileDto? {
        val row = conn.prepareStatement(
            "SELECT * FROM merchants WHERE id = ? OR merchant_code = ?",
        ).use { ps ->
            ps.setString(1, merchantIdOrCode)
            ps.setString(2, merchantIdOrCode)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else readMerchantRow(rs)
            }
        } ?: return null

        val merchantApproved = row.status == OnboardingStatus.SANDBOX_APPROVED ||
            row.status == OnboardingStatus.APPROVED_LIVE
        val accounts = loadAccounts(conn, row.id, merchantApproved)
        val documents = loadDocuments(conn, row.id)
        val credentials = loadCredentials(conn, row.id)

        val mandatoryTypes = ZambiaValidators.requiredDocumentsFor(
            businessType = row.businessType,
            smartInvoiceEnabled = row.zraSmartInvoice.enabled,
        ).filter { it.mandatory }.map { it.documentType }

        val submittedValidTypes = documents
            .filter { it.status != DocumentReviewStatus.REJECTED }
            .map { it.documentType }
            .toSet()

        val missingDocs = mandatoryTypes.filterNot { it in submittedValidTypes }

        return MerchantOnboardingProfileDto(
            id = row.id,
            merchantCode = row.merchantCode,
            businessName = row.businessName,
            tradingName = row.tradingName,
            businessType = row.businessType,
            pacraRegistrationNumber = row.pacraRegistrationNumber,
            zraTpin = row.zraTpin,
            contactFullName = row.contactFullName,
            contactEmail = row.contactEmail,
            contactPhone = row.contactPhone,
            emailVerified = row.emailVerified,
            physicalAddress = row.physicalAddress,
            province = row.province,
            district = row.district,
            websiteUrl = row.websiteUrl,
            status = row.status,
            complianceNotes = row.complianceNotes,
            requestedPaymentChannels = row.requestedPaymentChannels,
            settlementBank = row.settlementBank,
            zraSmartInvoice = row.zraSmartInvoice,
            accounts = accounts,
            documents = documents,
            missingRequiredDocuments = missingDocs,
            credentials = credentials,
            createdAt = row.createdAt,
            updatedAt = row.updatedAt,
        )
    }

    private fun loadAccounts(
        conn: Connection,
        merchantId: String,
        merchantApproved: Boolean,
    ): List<MerchantAccountDto> =
        conn.prepareStatement(
            "SELECT * FROM merchant_accounts WHERE merchant_id = ? ORDER BY created_at ASC",
        ).use { ps ->
            ps.setString(1, merchantId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            MerchantAccountDto(
                                id = rs.getString("id"),
                                merchantId = rs.getString("merchant_id"),
                                accountCode = rs.getString("account_code"),
                                accountName = rs.getString("account_name"),
                                channelType = MerchantChannelType.valueOf(rs.getString("channel_type")),
                                countryCode = rs.getString("country_code") ?: SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
                                callbackUrl = rs.getString("callback_url"),
                                servicePaymentNotificationsUrl = rs.getString("service_payment_notifications_url"),
                                ipWhitelist = rs.getString("ip_whitelist"),
                                settlementCurrency = rs.getString("settlement_currency"),
                                enabledTransactionMethods = rs.getString("enabled_transaction_methods")
                                    ?.let { CooperPayJson.decodeFromString<List<TransactionMethod>>(it) }
                                    ?: listOf(TransactionMethod.MOBILE_MONEY, TransactionMethod.BANK_CARD),
                                enabledTransactionTypes = rs.getString("enabled_transaction_types")
                                    ?.let { CooperPayJson.decodeFromString<List<TransactionType>>(it) }
                                    ?: listOf(TransactionType.COLLECTION),
                                enabledCurrencies = rs.getString("enabled_currencies")
                                    ?.let { CooperPayJson.decodeFromString<List<String>>(it) }
                                    ?: listOf(CooperPayConstants.DEFAULT_CURRENCY),
                                zraBranchId = rs.getString("zra_branch_id"),
                                zraDeviceSerialNo = rs.getString("zra_device_serial_no"),
                                smartInvoiceEnabled = rs.getBoolean("smart_invoice_enabled"),
                                active = rs.getBoolean("is_active"),
                                approved = merchantApproved,
                                createdAt = rs.getString("created_at"),
                            ),
                        )
                    }
                }
            }
        }

    private fun loadDocuments(conn: Connection, merchantId: String): List<KycDocumentDto> =
        conn.prepareStatement(
            "SELECT * FROM kyc_documents WHERE merchant_id = ? ORDER BY uploaded_at ASC",
        ).use { ps ->
            ps.setString(1, merchantId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            KycDocumentDto(
                                id = rs.getString("id"),
                                documentType = KycDocumentType.valueOf(rs.getString("document_type")),
                                fileName = rs.getString("file_name"),
                                documentReference = rs.getString("document_reference"),
                                mimeType = rs.getString("mime_type"),
                                sha256Checksum = rs.getString("sha256_checksum"),
                                status = DocumentReviewStatus.valueOf(rs.getString("review_status")),
                                notes = rs.getString("notes"),
                                uploadedAt = rs.getString("uploaded_at"),
                                reviewedAt = rs.getString("reviewed_at"),
                                reviewedBy = rs.getString("reviewed_by"),
                            ),
                        )
                    }
                }
            }
        }

    private fun loadCredentials(conn: Connection, merchantId: String): List<ApiCredentialSummaryDto> =
        conn.prepareStatement(
            "SELECT * FROM api_credentials WHERE merchant_id = ? ORDER BY created_at ASC",
        ).use { ps ->
            ps.setString(1, merchantId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            ApiCredentialSummaryDto(
                                id = rs.getString("id"),
                                accountId = rs.getString("account_id"),
                                environment = EnvironmentMode.valueOf(rs.getString("environment")),
                                publicKey = rs.getString("public_key"),
                                signingKey = rs.getString("signing_key"),
                                label = rs.getString("label"),
                                status = CredentialStatus.valueOf(rs.getString("status")),
                                createdAt = rs.getString("created_at"),
                                secretRotatedAt = rs.getString("secret_rotated_at"),
                                lastUsedAt = rs.getString("last_used_at"),
                                revokedAt = rs.getString("revoked_at"),
                            ),
                        )
                    }
                }
            }
        }

    private fun insertAuditLog(
        conn: Connection,
        merchantId: String,
        actor: String,
        action: String,
        details: String?,
        timestamp: String,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO compliance_audit_logs (id, merchant_id, actor, action, details, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, UUID.randomUUID().toString())
            ps.setString(2, merchantId)
            ps.setString(3, actor)
            ps.setString(4, action)
            ps.setString(5, details)
            ps.setString(6, timestamp)
            ps.executeUpdate()
        }
    }

    private data class MerchantRow(
        val id: String,
        val merchantCode: String,
        val businessName: String,
        val tradingName: String?,
        val businessType: BusinessType,
        val pacraRegistrationNumber: String?,
        val zraTpin: String,
        val contactFullName: String,
        val contactEmail: String,
        val contactPhone: String,
        val emailVerified: Boolean,
        val physicalAddress: String,
        val province: String,
        val district: String,
        val websiteUrl: String?,
        val status: OnboardingStatus,
        val complianceNotes: String?,
        val requestedPaymentChannels: List<PaymentChannel>,
        val settlementBank: SettlementBankDetails?,
        val zraSmartInvoice: ZraSmartInvoiceConfig,
        val createdAt: String,
        val updatedAt: String,
    )

    private fun readMerchantRow(rs: ResultSet): MerchantRow {
        val tpin = rs.getString("zra_tpin")
        val channelsJson = rs.getString("requested_payment_channels")
        val bankJson = rs.getString("settlement_bank_json")
        return MerchantRow(
            id = rs.getString("id"),
            merchantCode = rs.getString("merchant_code"),
            businessName = rs.getString("business_name"),
            tradingName = rs.getString("trading_name"),
            businessType = BusinessType.valueOf(rs.getString("business_type")),
            pacraRegistrationNumber = rs.getString("pacra_registration_number"),
            zraTpin = tpin,
            contactFullName = rs.getString("contact_full_name"),
            contactEmail = rs.getString("contact_email"),
            contactPhone = rs.getString("contact_phone"),
            emailVerified = rs.getBoolean("email_verified"),
            physicalAddress = rs.getString("physical_address"),
            province = rs.getString("province"),
            district = rs.getString("district"),
            websiteUrl = rs.getString("website_url"),
            status = OnboardingStatus.valueOf(rs.getString("onboarding_status")),
            complianceNotes = rs.getString("compliance_notes"),
            requestedPaymentChannels = CooperPayJson.decodeFromString(channelsJson),
            settlementBank = bankJson?.let { CooperPayJson.decodeFromString(it) },
            zraSmartInvoice = ZraSmartInvoiceConfig(
                enabled = rs.getBoolean("zra_smart_invoice_enabled"),
                tpin = tpin,
                bhfId = rs.getString("zra_bhf_id"),
                dvcSrlNo = rs.getString("zra_dvc_srl_no"),
                vatRegistered = rs.getBoolean("zra_vat_registered"),
                vsdcBaseUrl = rs.getString("zra_vsdc_base_url"),
            ),
            createdAt = rs.getString("created_at"),
            updatedAt = rs.getString("updated_at"),
        )
    }
}
