import type {
  ApiEnvelope,
  CollectionAckResponse,
  CollectionTransactionDto,
  CooperPaySettings,
  MerchantAccountDto,
  MerchantOnboardingProfileDto,
  MerchantRegistrationRequest,
  MerchantSummaryDto,
  MerchantWalletDto,
  PaymentIntentDto,
  PrnLookupResponse,
  ProvisionedCredentialDto,
  RefundDto,
  TransactionListResponse,
  ZraBranchDeviceDto,
  ZraFiscalInvoiceDto,
} from '../types/cooperPay';

export const DEFAULT_SETTINGS: CooperPaySettings = {
  baseUrl: 'http://localhost:8080',
  publicKey: 'cp_sbx_pk_cooperdemo000000000000000000000001',
  secretKey: 'cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001',
  adminApiKey: 'cooper-pay-dev-admin-key',
};

const STORAGE_KEY = 'cooper_pay_web_settings_v1';

export function loadSettings(): CooperPaySettings {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) return { ...DEFAULT_SETTINGS, ...JSON.parse(raw) };
  } catch {
    // ignore storage errors
  }
  return { ...DEFAULT_SETTINGS };
}

export function saveSettings(settings: CooperPaySettings): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(settings));
}

export class CooperPayApiClient {
  private settings: CooperPaySettings;

  constructor(settings: CooperPaySettings) {
    this.settings = settings;
  }

  private url(path: string): string {
    return `${this.settings.baseUrl.replace(/\/+$/, '')}${path}`;
  }

  private async request<T>(
    path: string,
    opts: {
      method?: string;
      body?: unknown;
      publicKey?: boolean;
      secretKey?: boolean;
      adminKey?: boolean;
    } = {},
  ): Promise<ApiEnvelope<T>> {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      'x-api-version': '1',
    };
    if (opts.publicKey) headers['public-key'] = this.settings.publicKey;
    if (opts.secretKey) headers['secret-key'] = this.settings.secretKey;
    if (opts.adminKey) headers['x-admin-api-key'] = this.settings.adminApiKey;

    const res = await fetch(this.url(path), {
      method: opts.method ?? 'GET',
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
    });

    const json = (await res.json()) as ApiEnvelope<T>;
    if (!res.ok) {
      const detail = json.errors?.map((e) => `${e.field}: ${e.message}`).join(' | ');
      throw new Error(detail || json.message || `HTTP ${res.status}`);
    }
    return json;
  }

  // Merchants & Onboarding
  listMerchants(search = '') {
    const q = search.trim() ? `?search=${encodeURIComponent(search.trim())}` : '';
    return this.request<MerchantSummaryDto[]>(`/api/merchants${q}`);
  }

  getMerchant(merchantId: string) {
    return this.request<MerchantOnboardingProfileDto>(`/api/merchants/${encodeURIComponent(merchantId)}`);
  }

  registerMerchant(payload: MerchantRegistrationRequest) {
    return this.request<MerchantOnboardingProfileDto>('/api/merchants/register', {
      method: 'POST',
      body: payload,
    });
  }

  createMerchantAccount(merchantId: string, payload: Record<string, unknown>) {
    return this.request<MerchantAccountDto>(`/api/merchants/${encodeURIComponent(merchantId)}/accounts`, {
      method: 'POST',
      body: payload,
    });
  }

  reviewMerchant(merchantId: string, decision: 'SANDBOX_APPROVED' | 'APPROVED_LIVE', notes: string) {
    return this.request<{ merchant: MerchantOnboardingProfileDto }>(
      `/api/compliance/merchants/${encodeURIComponent(merchantId)}/review`,
      {
        method: 'POST',
        adminKey: true,
        body: { reviewerName: 'Cooper Pay Portal Admin', decision, notes },
      },
    );
  }

  generateSecretKey(merchantId: string, accountId: string, environment: 'SANDBOX' | 'PRODUCTION') {
    return this.request<ProvisionedCredentialDto>(
      `/api/merchants/${encodeURIComponent(merchantId)}/accounts/${encodeURIComponent(accountId)}/credentials/generate-secret-key`,
      { method: 'POST', body: { environment } },
    );
  }

  generateNewKeys(merchantId: string, accountId: string, environment: 'SANDBOX' | 'PRODUCTION') {
    return this.request<ProvisionedCredentialDto>(
      `/api/merchants/${encodeURIComponent(merchantId)}/accounts/${encodeURIComponent(accountId)}/credentials/generate-new-keys`,
      { method: 'POST', body: { environment } },
    );
  }

  // Wallets
  getWalletBalances(currency?: string) {
    const q = currency ? `?currency=${encodeURIComponent(currency)}` : '';
    return this.request<{ merchant_wallets: MerchantWalletDto[] }>(`/data/wallet-balances${q}`, {
      publicKey: true,
      secretKey: true,
    });
  }

  transferWalletFunds(payload: {
    currency: string;
    source_wallet_type: string;
    destination_wallet_type: string;
    amount_minor: number;
    reference?: string;
  }) {
    return this.request('/data/wallet-transfers', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: payload,
    });
  }

  // Collections & PRN
  initializeCollection(payload: Record<string, unknown>) {
    return this.request<CollectionAckResponse>('/v1/collections/initialize', {
      method: 'POST',
      publicKey: true,
      body: payload,
    });
  }

  confirmCollection(internalReference: string) {
    return this.request<CollectionAckResponse>('/v1/collections/confirm', {
      method: 'POST',
      publicKey: true,
      body: { internal_reference: internalReference },
    });
  }

  lookupPrn(prn: string) {
    return this.request<PrnLookupResponse>(`/data/prn/${encodeURIComponent(prn)}`, {
      publicKey: true,
    });
  }

  collectForPaymentPrn(payload: Record<string, unknown>) {
    return this.request<CollectionAckResponse>('/v1/collections/collect-for-payment', {
      method: 'POST',
      publicKey: true,
      body: payload,
    });
  }

  getCollection(reference: string) {
    return this.request<CollectionTransactionDto>(`/collections/${encodeURIComponent(reference)}`, {
      publicKey: true,
      secretKey: true,
    });
  }

  listCollections(limit = 50) {
    return this.request<CollectionTransactionDto[]>(`/collections?limit=${limit}`, {
      publicKey: true,
      secretKey: true,
    });
  }

  // PaymentIntents & Refunds
  createPaymentIntent(payload: Record<string, unknown>) {
    return this.request<PaymentIntentDto>('/api/payments/intents', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: payload,
    });
  }

  confirmPaymentIntent(intentId: string, payload: Record<string, unknown>) {
    return this.request<PaymentIntentDto>(`/api/payments/intents/${encodeURIComponent(intentId)}/confirm`, {
      method: 'POST',
      publicKey: true,
      body: payload,
    });
  }

  completePaymentAction(intentId: string, payload: Record<string, unknown>) {
    return this.request<PaymentIntentDto>(`/api/payments/intents/${encodeURIComponent(intentId)}/complete-action`, {
      method: 'POST',
      publicKey: true,
      body: payload,
    });
  }

  capturePaymentIntent(intentId: string) {
    return this.request<PaymentIntentDto>(`/api/payments/intents/${encodeURIComponent(intentId)}/capture`, {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: {},
    });
  }

  cancelPaymentIntent(intentId: string) {
    return this.request<PaymentIntentDto>(`/api/payments/intents/${encodeURIComponent(intentId)}/cancel`, {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: { reason: 'Voided from Cooper Pay Web Portal' },
    });
  }

  createRefund(payload: { paymentIntentId: string; amountMinor?: number; reason: string; notes?: string }) {
    return this.request<RefundDto>('/api/payments/refunds', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: payload,
    });
  }

  listTransactions() {
    return this.request<TransactionListResponse>('/api/payments/transactions', {
      publicKey: true,
      secretKey: true,
    });
  }

  // ZRA Smart Invoice
  getZraDevice() {
    return this.request<ZraBranchDeviceDto>('/api/zra/device', { publicKey: true, secretKey: true });
  }

  initializeZraDevice(payload: Record<string, unknown>) {
    return this.request<ZraBranchDeviceDto>('/api/zra/device/initialize', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: payload,
    });
  }

  listZraInvoices(limit = 50) {
    return this.request<ZraFiscalInvoiceDto[]>(`/api/zra/invoices?limit=${limit}`, {
      publicKey: true,
      secretKey: true,
    });
  }

  submitManualZraInvoice(payload: Record<string, unknown>) {
    return this.request<ZraFiscalInvoiceDto>('/api/zra/invoices', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: payload,
    });
  }

  issueZraCreditNote(cisInvcNo: string) {
    return this.request<ZraFiscalInvoiceDto>(`/api/zra/invoices/${encodeURIComponent(cisInvcNo)}/credit-note`, {
      method: 'POST',
      publicKey: true,
      secretKey: true,
      body: { reason: 'REFUND' },
    });
  }

  retryPendingZraInvoices() {
    return this.request('/api/zra/invoices/retry-pending', {
      method: 'POST',
      publicKey: true,
      secretKey: true,
    });
  }
}
