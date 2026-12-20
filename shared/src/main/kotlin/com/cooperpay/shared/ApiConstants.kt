package com.cooperpay.shared

object CooperPayConstants {
    const val PLATFORM_NAME = "Cooper Pay"
    const val API_VERSION_HEADER = "x-api-version"
    const val CURRENT_API_VERSION = "1"
    val SUPPORTED_API_VERSIONS: Set<String> = setOf("1")

    const val PUBLIC_KEY_HEADER = "public-key"
    const val SECRET_KEY_HEADER = "secret-key"
    const val IDEMPOTENCY_KEY_HEADER = "idempotency-key"
    const val IDEMPOTENT_REPLAYED_HEADER = "x-idempotent-replayed"
    const val WEBHOOK_SIGNATURE_HEADER = "x-cooperpay-signature"
    const val HMAC_SIGNATURE_HEADER = "hmac-signature"
    const val RSA_SIGNATURE_HEADER = "rsa-signature"
    const val ADMIN_API_KEY_HEADER = "x-admin-api-key"
    const val REQUEST_ID_HEADER = "x-request-id"

    const val COMPLIANCE_EMAIL = "compliance@cooperpay.co.zm"
    const val SUPPORT_EMAIL = "support@cooperpay.co.zm"

    const val SANDBOX_BASE_URL = "https://sandbox-api.cooperpay.co.zm"
    const val PRODUCTION_BASE_URL = "https://api.cooperpay.co.zm"
    const val LOCAL_EMULATOR_BASE_URL = "http://10.0.2.2:8080"

    const val DEFAULT_CURRENCY = "ZMW"
    const val DEFAULT_ZRA_BRANCH_ID = "000"

    // Pre-provisioned deterministic Sandbox Demo Merchant credentials (for local dev & demo app)
    const val SANDBOX_DEMO_MERCHANT_NAME = "Cooper Pay Sandbox Merchant"
    const val SANDBOX_DEMO_ACCOUNT_NAME = "Cooper Pay Checkout"
    const val SANDBOX_DEMO_PUBLIC_KEY = "cp_sbx_pk_cooperdemo000000000000000000000001"
    const val SANDBOX_DEMO_SECRET_KEY = "cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001"
    const val SANDBOX_DEMO_SIGNING_KEY = "cp_sbx_sig_cooperdemo00000000000000000000000000000000000001"
}
