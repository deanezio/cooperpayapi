# Cooper Pay — Merchant Registration & Zambian KYC

Any business, app/website operator, or government MDA interested in integrating with the **Cooper Pay API** must register and satisfy Zambian compliance / KYC requirements before receiving API credentials.

You can onboard either:
1. **Via the Cooper Pay Registration API** (`POST /api/merchants/register` and `POST /api/merchants/{merchantId}/documents`), **or**
2. **By emailing Cooper Pay Compliance** at **[compliance@cooperpay.co.zm](mailto:compliance@cooperpay.co.zm)** with the required documents below.

Once Cooper Pay Compliance completes due-diligence, your merchant account is approved for **Sandbox UAT** (`SANDBOX_APPROVED`) and, upon full KYC clearance and UAT sign-off, promoted to **Production** (`APPROVED_LIVE`).

---

## Required Zambian Compliance / KYC Documents

| Document Type (`documentType`) | Applies To | Description |
| :--- | :--- | :--- |
| `PACRA_CERTIFICATE` | Companies, Sole Proprietors, Partnerships, NGOs | Certified PACRA Certificate of Incorporation / Business Name Registration (plus Directors printout for Limited Companies). |
| `ZRA_TPIN_CERTIFICATE` | All Entities | Official 10-digit **ZRA Taxpayer Identification Number (TPIN)** certificate. |
| `ZRA_TAX_CLEARANCE` | Businesses & NGOs | Current valid **ZRA Tax Clearance Certificate (TCC)**. |
| `DIRECTORS_ID` | Businesses & NGOs | Certified copies of **Zambian NRC or Passport** for Directors / Beneficial Owners (>= 10% ownership). |
| `BANK_CONFIRMATION_LETTER` | All Entities | Zambian commercial bank confirmation letter verifying ZMW (and optional USD) settlement account details. |
| `BOARD_RESOLUTION` | Limited Companies & NGOs | Signed Board / Trustees Resolution authorizing Cooper Pay API integration and designated signatories. |
| `PROOF_OF_ADDRESS` | Businesses & NGOs | Recent utility bill (ZESCO/water), council rates receipt, or lease agreement (< 3 months). |
| `MDA_AUTHORIZATION_LETTER` | Government MDAs | Official authorization letter from the Controlling Officer / Permanent Secretary. |
| `ZRA_SMART_INVOICE_APPROVAL` | Mandatory if `zraSmartInvoice.enabled = true` | ZRA Smart Invoice **VSDC / OSCU** device activation confirmation containing `bhfId` (3-digit Branch ID) and `dvcSrlNo` (Device Serial Number). |

---

## ZRA Smart Invoice Onboarding Metadata

To make every merchant account ready for automatic ZRA Smart Invoice fiscalization when payments succeed, Cooper Pay captures ZRA's core VSDC initialization parameters (`InitInfoReq`) during onboarding:

* **`zraTpin`** — 10-digit Taxpayer Identification Number (e.g. `"1001234567"`)
* **`bhfId`** — 3-digit Branch Office ID (e.g. `"000"` for Head Office, `"001"` for a secondary branch/channel)
* **`dvcSrlNo`** — ZRA VSDC / OSCU Device Serial Number (max 100 characters)

---

## Quickstart Walkthrough (Example: Acme Commerce Zambia)

### 1. Check Registration Requirements
```bash
curl -X GET "http://localhost:8080/api/registration/requirements?businessType=LIMITED_COMPANY&smartInvoiceEnabled=true" \
  -H "x-api-version: 1"
```

### 2. Register Merchant
```bash
curl -X POST "http://localhost:8080/api/merchants/register" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -d '{
    "businessName": "Acme Commerce Zambia Limited",
    "tradingName": "Acme Commerce",
    "businessType": "LIMITED_COMPANY",
    "pacraRegistrationNumber": "120260012345",
    "zraTpin": "1001234567",
    "contactFullName": "Chanda Mwansa",
    "contactEmail": "finance@acmecommerce.co.zm",
    "contactPhone": "0971234567",
    "physicalAddress": "Plot 42 Cairo Road, Lusaka",
    "province": "Lusaka",
    "district": "Lusaka",
    "websiteUrl": "https://acmecommerce.co.zm",
    "callbackUrl": "https://api.acmecommerce.co.zm/webhooks/cooper-pay",
    "defaultAccountName": "Acme Mobile App",
    "defaultChannelType": "MOBILE_APP",
    "settlementBank": {
      "bankName": "Zanaco",
      "branchName": "Cairo Road Business Centre",
      "accountName": "Acme Commerce Zambia Limited",
      "accountNumber": "0123456789012",
      "currency": "ZMW"
    },
    "zraSmartInvoice": {
      "enabled": true,
      "bhfId": "000",
      "dvcSrlNo": "ZRA-VSDC-ACME-0001",
      "vatRegistered": true
    }
  }'
```

### 3. Add a Second Account for Acme Web Store
```bash
curl -X POST "http://localhost:8080/api/merchants/{merchantId}/accounts" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -d '{
    "accountName": "Acme Web Store",
    "channelType": "WEBSITE",
    "callbackUrl": "https://acmecommerce.co.zm/api/cooper-pay/webhook",
    "settlementCurrency": "ZMW",
    "zraBranchId": "001",
    "zraDeviceSerialNo": "ZRA-VSDC-ACME-0002",
    "smartInvoiceEnabled": true
  }'
```

### 4. Submit Mandatory KYC Documents
Submit each document via `POST /api/merchants/{merchantId}/documents`. Once all mandatory documents are uploaded, the merchant automatically transitions to `UNDER_REVIEW`.

### 5. Compliance Approval & Credential Provisioning
Cooper Pay Compliance reviews and approves via `POST /api/compliance/merchants/{merchantId}/review` (with `x-admin-api-key`), which automatically issues Sandbox (`cp_sbx_pk_*` / `cp_sbx_sk_*`) or Production (`cp_live_pk_*` / `cp_live_sk_*`) credentials.
