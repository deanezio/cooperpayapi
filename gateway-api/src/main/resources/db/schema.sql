-- Cooper Pay Zambia Payment Gateway Schema
-- Compatible with PostgreSQL 14+ and H2 (MODE=PostgreSQL)

CREATE TABLE IF NOT EXISTS merchants (
    id VARCHAR(36) PRIMARY KEY,
    merchant_code VARCHAR(32) NOT NULL UNIQUE,
    business_name VARCHAR(200) NOT NULL,
    trading_name VARCHAR(200),
    business_type VARCHAR(40) NOT NULL,
    pacra_registration_number VARCHAR(80),
    zra_tpin VARCHAR(10) NOT NULL UNIQUE,
    contact_full_name VARCHAR(150) NOT NULL,
    contact_email VARCHAR(180) NOT NULL,
    contact_phone VARCHAR(20) NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT TRUE,
    physical_address TEXT NOT NULL,
    province VARCHAR(80) NOT NULL,
    district VARCHAR(80) NOT NULL,
    website_url VARCHAR(255),
    onboarding_status VARCHAR(40) NOT NULL,
    compliance_notes TEXT,
    requested_payment_channels TEXT NOT NULL,
    settlement_bank_json TEXT,
    zra_smart_invoice_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    zra_bhf_id VARCHAR(3) NOT NULL DEFAULT '000',
    zra_dvc_srl_no VARCHAR(100),
    zra_vat_registered BOOLEAN NOT NULL DEFAULT FALSE,
    zra_vsdc_base_url VARCHAR(255),
    created_at VARCHAR(40) NOT NULL,
    updated_at VARCHAR(40) NOT NULL
);

CREATE TABLE IF NOT EXISTS merchant_accounts (
    id VARCHAR(36) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_code VARCHAR(32) NOT NULL UNIQUE,
    account_name VARCHAR(160) NOT NULL,
    channel_type VARCHAR(40) NOT NULL,
    country_code VARCHAR(8) NOT NULL DEFAULT 'ZM',
    callback_url VARCHAR(500),
    service_payment_notifications_url VARCHAR(500),
    ip_whitelist TEXT,
    settlement_currency VARCHAR(10) NOT NULL DEFAULT 'ZMW',
    enabled_transaction_methods TEXT NOT NULL DEFAULT '["MOBILE_MONEY","BANK_CARD"]',
    enabled_transaction_types TEXT NOT NULL DEFAULT '["COLLECTION"]',
    enabled_currencies TEXT NOT NULL DEFAULT '["ZMW"]',
    zra_branch_id VARCHAR(3) NOT NULL DEFAULT '000',
    zra_device_serial_no VARCHAR(100),
    smart_invoice_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_merchant_accounts_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE
);

ALTER TABLE merchants ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NOT NULL DEFAULT 'ZM';
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS service_payment_notifications_url VARCHAR(500);
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS ip_whitelist TEXT;
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS enabled_transaction_methods TEXT NOT NULL DEFAULT '["MOBILE_MONEY","BANK_CARD"]';
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS enabled_transaction_types TEXT NOT NULL DEFAULT '["COLLECTION"]';
ALTER TABLE merchant_accounts ADD COLUMN IF NOT EXISTS enabled_currencies TEXT NOT NULL DEFAULT '["ZMW"]';

CREATE TABLE IF NOT EXISTS kyc_documents (
    id VARCHAR(36) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    document_type VARCHAR(60) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    document_reference VARCHAR(500) NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    sha256_checksum VARCHAR(128),
    review_status VARCHAR(30) NOT NULL,
    notes TEXT,
    uploaded_at VARCHAR(40) NOT NULL,
    reviewed_at VARCHAR(40),
    reviewed_by VARCHAR(150),
    CONSTRAINT fk_kyc_documents_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT uq_kyc_merchant_doc_type UNIQUE (merchant_id, document_type)
);

CREATE TABLE IF NOT EXISTS api_credentials (
    id VARCHAR(36) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    environment VARCHAR(20) NOT NULL,
    public_key VARCHAR(128) NOT NULL UNIQUE,
    signing_key VARCHAR(128) NOT NULL DEFAULT '',
    secret_key_hash VARCHAR(255) NOT NULL,
    label VARCHAR(120),
    status VARCHAR(20) NOT NULL,
    created_at VARCHAR(40) NOT NULL,
    revoked_at VARCHAR(40),
    last_used_at VARCHAR(40),
    secret_rotated_at VARCHAR(40),
    CONSTRAINT fk_api_credentials_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_api_credentials_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

ALTER TABLE api_credentials ADD COLUMN IF NOT EXISTS signing_key VARCHAR(128) NOT NULL DEFAULT '';
ALTER TABLE api_credentials ADD COLUMN IF NOT EXISTS last_used_at VARCHAR(40);
ALTER TABLE api_credentials ADD COLUMN IF NOT EXISTS secret_rotated_at VARCHAR(40);

CREATE TABLE IF NOT EXISTS compliance_audit_logs (
    id VARCHAR(36) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    actor VARCHAR(150) NOT NULL,
    action VARCHAR(80) NOT NULL,
    details TEXT,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_compliance_audit_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_merchant_accounts_merchant_id ON merchant_accounts(merchant_id);
CREATE INDEX IF NOT EXISTS idx_kyc_documents_merchant_id ON kyc_documents(merchant_id);
CREATE INDEX IF NOT EXISTS idx_api_credentials_merchant_id ON api_credentials(merchant_id);
CREATE INDEX IF NOT EXISTS idx_api_credentials_account_env ON api_credentials(account_id, environment);
CREATE INDEX IF NOT EXISTS idx_compliance_audit_merchant_id ON compliance_audit_logs(merchant_id);

-- ============================================================================
-- Cooper Pay Payment Processing, Refunds, Idempotency & Webhooks Tables
-- ============================================================================

CREATE TABLE IF NOT EXISTS payment_tokens (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    environment VARCHAR(20) NOT NULL,
    method_type VARCHAR(30) NOT NULL,
    summary_json TEXT NOT NULL,
    sandbox_fingerprint VARCHAR(128) NOT NULL,
    reusable BOOLEAN NOT NULL DEFAULT FALSE,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_payment_tokens_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_payment_tokens_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS payment_intents (
    id VARCHAR(64) PRIMARY KEY,
    client_secret VARCHAR(128) NOT NULL UNIQUE,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    environment VARCHAR(20) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(10) NOT NULL,
    capture_method VARCHAR(20) NOT NULL,
    status VARCHAR(32) NOT NULL,
    amount_authorized_minor BIGINT NOT NULL DEFAULT 0,
    amount_captured_minor BIGINT NOT NULL DEFAULT 0,
    amount_refunded_minor BIGINT NOT NULL DEFAULT 0,
    description TEXT,
    customer_email VARCHAR(180),
    customer_name VARCHAR(160),
    payment_token_id VARCHAR(64),
    payment_method_json TEXT,
    next_action_json TEXT,
    failure_code VARCHAR(80),
    failure_message TEXT,
    idempotency_key VARCHAR(128),
    zra_fiscal_receipt_json TEXT,
    metadata_json TEXT NOT NULL,
    created_at VARCHAR(40) NOT NULL,
    updated_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_payment_intents_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_payment_intents_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS refunds (
    id VARCHAR(64) PRIMARY KEY,
    payment_intent_id VARCHAR(64) NOT NULL,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(10) NOT NULL,
    status VARCHAR(20) NOT NULL,
    reason VARCHAR(40) NOT NULL,
    notes TEXT,
    zra_credit_note_number VARCHAR(80),
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_refunds_payment_intent FOREIGN KEY (payment_intent_id) REFERENCES payment_intents(id) ON DELETE CASCADE,
    CONSTRAINT fk_refunds_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_refunds_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS idempotency_records (
    account_id VARCHAR(36) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    http_method VARCHAR(16) NOT NULL,
    request_path VARCHAR(255) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    http_status INT NOT NULL,
    response_body_json TEXT NOT NULL,
    created_at VARCHAR(40) NOT NULL,
    PRIMARY KEY (account_id, idempotency_key, http_method, request_path)
);

CREATE TABLE IF NOT EXISTS webhook_endpoints (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    url VARCHAR(500) NOT NULL,
    description TEXT,
    signing_secret VARCHAR(128) NOT NULL,
    enabled_events_json TEXT NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_webhook_endpoints_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_webhook_endpoints_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS webhook_events (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    event_name VARCHAR(80) NOT NULL,
    resource_id VARCHAR(64) NOT NULL,
    payload_json TEXT NOT NULL,
    signature_header VARCHAR(128) NOT NULL,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_webhook_events_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_webhook_events_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS webhook_deliveries (
    id VARCHAR(64) PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL,
    endpoint_id VARCHAR(64) NOT NULL,
    target_url VARCHAR(500) NOT NULL,
    signature_header VARCHAR(128) NOT NULL,
    delivered BOOLEAN NOT NULL,
    response_status_code INT,
    response_summary TEXT NOT NULL,
    attempt_number INT NOT NULL DEFAULT 1,
    attempted_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_webhook_deliveries_event FOREIGN KEY (event_id) REFERENCES webhook_events(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_payment_tokens_account ON payment_tokens(account_id);
CREATE INDEX IF NOT EXISTS idx_payment_intents_account ON payment_intents(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_refunds_intent ON refunds(payment_intent_id);
CREATE INDEX IF NOT EXISTS idx_webhook_endpoints_account ON webhook_endpoints(account_id);
CREATE INDEX IF NOT EXISTS idx_webhook_events_account ON webhook_events(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_webhook_deliveries_event ON webhook_deliveries(event_id);

-- ============================================================================
-- Cooper Pay Merchant Currency Wallets & Balance Inquiry Tables
-- ============================================================================

CREATE TABLE IF NOT EXISTS merchant_wallets (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    currency VARCHAR(10) NOT NULL,
    wallet_type VARCHAR(32) NOT NULL,
    available_balance_minor BIGINT NOT NULL DEFAULT 0,
    uncleared_balance_minor BIGINT NOT NULL DEFAULT 0,
    reserve_balance_minor BIGINT NOT NULL DEFAULT 0,
    updated_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_merchant_wallets_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_merchant_wallets_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE,
    CONSTRAINT uq_merchant_wallets_acc_curr_type UNIQUE (account_id, currency, wallet_type)
);

CREATE TABLE IF NOT EXISTS wallet_transfers (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    currency VARCHAR(10) NOT NULL,
    source_wallet_type VARCHAR(32) NOT NULL,
    destination_wallet_type VARCHAR(32) NOT NULL,
    amount_minor BIGINT NOT NULL,
    reference VARCHAR(120),
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_wallet_transfers_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_merchant_wallets_account_currency ON merchant_wallets(account_id, currency);
CREATE INDEX IF NOT EXISTS idx_wallet_transfers_account ON wallet_transfers(account_id, created_at);

-- ============================================================================
-- Cooper Pay GovBill-Aligned Collections, PRN Service Payments & Dual Callbacks
-- ============================================================================

CREATE TABLE IF NOT EXISTS gateway_collections (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    environment VARCHAR(20) NOT NULL,
    merchant_reference VARCHAR(120) NOT NULL,
    internal_reference VARCHAR(64) NOT NULL UNIQUE,
    transaction_type VARCHAR(32) NOT NULL,
    transaction_method VARCHAR(32) NOT NULL,
    request_currency VARCHAR(10) NOT NULL,
    request_amount_minor BIGINT NOT NULL,
    transaction_currency VARCHAR(10) NOT NULL,
    transaction_amount_minor BIGINT NOT NULL,
    transaction_charge_minor BIGINT NOT NULL DEFAULT 0,
    charge_customer BOOLEAN NOT NULL DEFAULT FALSE,
    total_credit_minor BIGINT NOT NULL DEFAULT 0,
    provider_code VARCHAR(64) NOT NULL,
    institution_name VARCHAR(120) NOT NULL,
    transaction_account VARCHAR(120),
    customer_name VARCHAR(160),
    customer_email VARCHAR(180),
    description TEXT,
    redirect_url VARCHAR(500),
    payment_url VARCHAR(500),
    prn VARCHAR(64),
    prn_status VARCHAR(32),
    transaction_status VARCHAR(32) NOT NULL,
    status_message TEXT NOT NULL,
    zra_fiscal_receipt_json TEXT,
    created_at VARCHAR(40) NOT NULL,
    updated_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_gateway_collections_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_gateway_collections_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE,
    CONSTRAINT uq_gateway_collections_account_mref UNIQUE (account_id, merchant_reference)
);

CREATE TABLE IF NOT EXISTS prn_payments (
    prn VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    internal_reference VARCHAR(64) NOT NULL,
    currency VARCHAR(10) NOT NULL,
    amount_minor BIGINT NOT NULL,
    paid_at VARCHAR(40) NOT NULL
);

CREATE TABLE IF NOT EXISTS callback_dispatch_logs (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    event VARCHAR(64) NOT NULL,
    internal_reference VARCHAR(64) NOT NULL,
    merchant_reference VARCHAR(120) NOT NULL,
    target_url VARCHAR(500) NOT NULL,
    hmac_signature VARCHAR(128) NOT NULL,
    rsa_signature TEXT NOT NULL,
    canonical_signing_string VARCHAR(300) NOT NULL,
    payload_json TEXT NOT NULL,
    delivered BOOLEAN NOT NULL,
    response_status_code INT,
    response_summary TEXT NOT NULL,
    attempt_count INT NOT NULL DEFAULT 1,
    created_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_callback_logs_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_gateway_collections_account ON gateway_collections(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_callback_logs_account ON callback_dispatch_logs(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_callback_logs_internal_ref ON callback_dispatch_logs(internal_reference);

-- ============================================================================
-- Zambia Revenue Authority (ZRA) Smart Invoice VSDC/OSCU Fiscalization Tables
-- ============================================================================

CREATE TABLE IF NOT EXISTS zra_branch_devices (
    account_id VARCHAR(36) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    tpin VARCHAR(10) NOT NULL,
    bhf_id VARCHAR(3) NOT NULL DEFAULT '000',
    dvc_srl_no VARCHAR(100) NOT NULL,
    vsdc_mode VARCHAR(32) NOT NULL DEFAULT 'SANDBOX_SIMULATOR',
    vsdc_base_url VARCHAR(255) NOT NULL,
    sdc_id VARCHAR(64),
    mrc_no VARCHAR(64),
    cmc_key VARCHAR(255),
    last_invc_no BIGINT NOT NULL DEFAULT 0,
    last_rcpt_no BIGINT NOT NULL DEFAULT 0,
    initialized BOOLEAN NOT NULL DEFAULT FALSE,
    initialized_at VARCHAR(40),
    updated_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_zra_devices_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_zra_devices_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS zra_fiscal_invoices (
    id VARCHAR(64) PRIMARY KEY,
    merchant_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    cis_invc_no VARCHAR(64) NOT NULL UNIQUE,
    invoice_seq_no BIGINT NOT NULL,
    org_cis_invc_no VARCHAR(64),
    source_payment_ref VARCHAR(120),
    rcpt_ty_cd VARCHAR(4) NOT NULL,
    tpin VARCHAR(10) NOT NULL,
    bhf_id VARCHAR(3) NOT NULL,
    sdc_id VARCHAR(64),
    mrc_no VARCHAR(64),
    rcpt_no BIGINT,
    tot_rcpt_no BIGINT,
    intrl_data VARCHAR(128),
    rcpt_sign VARCHAR(128),
    vsdc_rcpt_pbct_date VARCHAR(32),
    qr_code_url VARCHAR(500),
    currency VARCHAR(10) NOT NULL,
    tot_taxbl_amt_minor BIGINT NOT NULL,
    tot_tax_amt_minor BIGINT NOT NULL,
    tot_amt_minor BIGINT NOT NULL,
    vat_cat_cd VARCHAR(10) NOT NULL,
    pmt_ty_cd VARCHAR(8) NOT NULL,
    fiscal_status VARCHAR(24) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 1,
    last_error TEXT,
    vsdc_request_json TEXT NOT NULL,
    vsdc_response_json TEXT,
    created_at VARCHAR(40) NOT NULL,
    updated_at VARCHAR(40) NOT NULL,
    CONSTRAINT fk_zra_invoices_merchant FOREIGN KEY (merchant_id) REFERENCES merchants(id) ON DELETE CASCADE,
    CONSTRAINT fk_zra_invoices_account FOREIGN KEY (account_id) REFERENCES merchant_accounts(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_zra_invoices_account_status ON zra_fiscal_invoices(account_id, fiscal_status);
CREATE INDEX IF NOT EXISTS idx_zra_invoices_source_ref ON zra_fiscal_invoices(account_id, source_payment_ref);
