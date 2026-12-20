export interface ApiEnvelope<T> {
  status: string;
  httpStatus: number;
  code: string;
  message: string;
  retryable?: boolean;
  requestId?: string;
  timestamp?: string;
  data?: T;
  errors?: Array<{ field: string; code: string; message: string }>;
}

export interface CooperPaySettings {
  baseUrl: string;
  publicKey: string;
  secretKey: string;
  adminApiKey: string;
}

export interface ZraFiscalReceiptDto {
  receiptNumber: string;
  fiscalCode: string;
  tpin: string;
  branchId: string;
  qrVerificationUrl: string;
  issuedAt: string;
  cisInvcNo?: string;
  rcptNo?: number;
  sdcId?: string;
  mrcNo?: string;
  intrlData?: string;
  rcptSign?: string;
  totTaxblAmt?: number;
  totTaxAmt?: number;
  totAmt?: number;
  vatCatCd?: string;
  fiscalStatus: string;
}

export interface MerchantSummaryDto {
  id: string;
  merchantCode: string;
  businessName: string;
  tradingName?: string;
  businessType: string;
  zraTpin: string;
  contactFullName: string;
  contactEmail: string;
  contactPhone: string;
  emailVerified: boolean;
  status: string;
  smartInvoiceEnabled: boolean;
  accountCount: number;
  createdAt: string;
}

export interface MerchantAccountDto {
  id: string;
  merchantId: string;
  accountCode: string;
  accountName: string;
  channelType: string;
  countryCode: string;
  callbackUrl?: string;
  servicePaymentNotificationsUrl?: string;
  ipWhitelist?: string;
  settlementCurrency: string;
  enabledTransactionMethods: string[];
  enabledTransactionTypes: string[];
  enabledCurrencies: string[];
  zraBranchId: string;
  zraDeviceSerialNo?: string;
  smartInvoiceEnabled: boolean;
  active: boolean;
  approved: boolean;
  createdAt: string;
}

export interface ApiCredentialSummaryDto {
  id: string;
  accountId: string;
  environment: 'SANDBOX' | 'PRODUCTION';
  publicKey: string;
  signingKey: string;
  secretKeyStatus: string;
  status: 'ACTIVE' | 'REVOKED';
  createdAt: string;
}

export interface ProvisionedCredentialDto {
  id: string;
  accountId: string;
  accountCode: string;
  environment: 'SANDBOX' | 'PRODUCTION';
  baseUrl: string;
  publicKey: string;
  signingKey: string;
  secretKey?: string;
  createdAt: string;
}

export interface MerchantOnboardingProfileDto {
  id: string;
  merchantCode: string;
  businessName: string;
  tradingName?: string;
  businessType: string;
  pacraRegistrationNumber?: string;
  zraTpin: string;
  contactFullName: string;
  contactEmail: string;
  contactPhone: string;
  emailVerified: boolean;
  physicalAddress: string;
  province: string;
  district: string;
  websiteUrl?: string;
  status: string;
  zraSmartInvoice: {
    enabled: boolean;
    bhfId: string;
    dvcSrlNo?: string;
    vatRegistered: boolean;
  };
  accounts: MerchantAccountDto[];
  credentials: ApiCredentialSummaryDto[];
  createdAt: string;
}

export interface MerchantRegistrationRequest {
  businessName: string;
  tradingName?: string;
  businessType: 'LIMITED_COMPANY' | 'SOLE_PROPRIETORSHIP' | 'PARTNERSHIP' | 'GOVERNMENT_MDA' | 'NGO_TRUST';
  pacraRegistrationNumber?: string;
  zraTpin: string;
  contactFullName: string;
  contactEmail: string;
  contactPhone: string;
  physicalAddress: string;
  province: string;
  district: string;
  websiteUrl?: string;
  callbackUrl?: string;
  defaultAccountName: string;
  defaultChannelType: 'MOBILE_APP' | 'WEBSITE' | 'POS' | 'GOVERNMENT_MDA' | 'API_BACKEND';
  requestedPaymentChannels: string[];
  zraSmartInvoice: {
    enabled: boolean;
    bhfId: string;
    dvcSrlNo?: string;
    vatRegistered: boolean;
  };
}

export interface MerchantWalletDto {
  available_balance: number;
  actual_balance: number;
  currency: string;
  uncleared_balance: number;
  reserve_balance: number;
  wallet_type: 'MERCHANT_COLLECTION' | 'MERCHANT_PAYOUT' | 'SERVICE_PAYMENTS';
}

export interface CollectionAckResponse {
  internal_reference: string;
  merchant_reference: string;
  payment_url?: string;
  transaction_status: string;
  request_amount?: number;
  transaction_charge?: number;
  transaction_amount?: number;
  total_credit?: number;
  prn?: string;
  prn_status?: string;
}

export interface CollectionTransactionDto {
  id: number;
  merchant_reference: string;
  internal_reference: string;
  transaction_type: string;
  transaction_method: string;
  transaction_currency: string;
  transaction_amount: number;
  transaction_charge: number;
  institution_name: string;
  provider_code: string;
  transaction_account?: string;
  payment_url?: string;
  prn?: string;
  prn_status?: string;
  transaction_status: string;
  status_message: string;
  zra_fiscal_receipt?: ZraFiscalReceiptDto;
  created_at: string;
}

export interface PrnLookupResponse {
  prn: string;
  status: 'ELIGIBLE' | 'INVALID' | 'EXPIRED' | 'ALREADY_PAID';
  eligible: boolean;
  authority: string;
  taxpayerName?: string;
  currency: string;
  amountDue?: number;
  message: string;
}

export interface NextActionDto {
  type: 'THREE_DS_CHALLENGE' | 'MOBILE_MONEY_PROMPT' | 'BANK_TRANSFER_INSTRUCTIONS' | 'WALLET_AUTHORIZATION';
  challengeId: string;
  title: string;
  instructions: string;
  sandboxHint?: string;
  ussdCode?: string;
  bankAccountName?: string;
  bankAccountNumber?: string;
  bankRoutingCode?: string;
  bankReference?: string;
}

export interface PaymentIntentDto {
  id: string;
  clientSecret: string;
  amountMinor: number;
  currency: string;
  captureMethod: 'AUTOMATIC' | 'MANUAL';
  status: string;
  amountAuthorizedMinor: number;
  amountCapturedMinor: number;
  amountRefundedMinor: number;
  description?: string;
  customerEmail?: string;
  customerName?: string;
  paymentMethod?: {
    type: string;
    displayLabel: string;
  };
  nextAction?: NextActionDto;
  failureCode?: string;
  failureMessage?: string;
  zraFiscalReceipt?: ZraFiscalReceiptDto;
  createdAt: string;
}

export interface RefundDto {
  id: string;
  paymentIntentId: string;
  amountMinor: number;
  currency: string;
  status: string;
  reason: string;
  notes?: string;
  zraCreditNoteNumber?: string;
  createdAt: string;
}

export interface TransactionListResponse {
  stats: {
    totalIntents: number;
    succeededCount: number;
    requiresCaptureCount: number;
    failedCount: number;
    canceledCount: number;
    totalCapturedMinorByCurrency: Record<string, number>;
    totalRefundedMinorByCurrency: Record<string, number>;
  };
  intents: PaymentIntentDto[];
  refunds: RefundDto[];
}

export interface ZraBranchDeviceDto {
  tpin: string;
  bhfId: string;
  dvcSrlNo: string;
  vsdcMode: 'SANDBOX_SIMULATOR' | 'LIVE_VSDC_HTTP';
  vsdcBaseUrl: string;
  sdcId?: string;
  mrcNo?: string;
  initialized: boolean;
  lastInvcNo: number;
  lastRcptNo: number;
}

export interface ZraFiscalInvoiceDto {
  id: string;
  cisInvcNo: string;
  orgCisInvcNo?: string;
  rcptTyCd: string;
  tpin: string;
  bhfId: string;
  sdcId?: string;
  rcptNo?: number;
  rcptSign?: string;
  qrCodeUrl?: string;
  currency: string;
  totTaxblAmt: number;
  totTaxAmt: number;
  totAmt: number;
  vatCatCd: string;
  fiscalStatus: string;
  updatedAt: string;
}
