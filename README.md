# Cooper Pay — Standalone Payment Gateway API

Standalone Kotlin/Ktor REST API server for the **Cooper Pay** payment gateway (`C:\Users\GEZ-2\Documents\Cooper_Pay_API`), implementing the complete GovBill-aligned gateway architecture tailored for Zambia (`ZMW` & `USD`, MTN MoMo ZM, Airtel Money ZM, Zamtel Kwacha, Visa/Mastercard, ZRA PRN & Smart Invoice).

## Quick Start (Windows)

Double-click **`start-cooper-pay-api.bat`**, or run:

```powershell
cd C:\Users\GEZ-2\Documents\Cooper_Pay_API
.\gradlew.bat :gateway-api:run
```

- **Swagger UI:** `http://localhost:8080/docs`
- **Merchant Web Dashboard:** `http://localhost:8080/dashboard` *(Add Merchant, Multi-Account Keys, Wallets & Transfers, Transactions & Refunds, ZRA Smart Invoice, Webhooks)*
- **Hosted Customer Checkout:** `http://localhost:8080/pay` *(Mobile Money ZM, Visa/Mastercard + 3DS2, ZRA PRN, NFS Bank / Wallet, ZRA QR Receipt)*
- **OpenAPI 3.0 Spec:** `http://localhost:8080/openapi.yaml`
- **RSA Public Key (`.pem`):** `http://localhost:8080/keys/cooperpay-sandbox.public.key.pem`
- **Health Check:** `http://localhost:8080/health`

## Standalone Client Frontends
- **React + Vite Web Client (`web-client/`):**
  ```powershell
  cd web-client
  npm install
  npm run dev
  ```
  Opens on `http://localhost:5173` with Customer Checkout + full Merchant Portal (including Add Merchant onboarding wizard, Wallets, Transactions/Refunds, and ZRA Smart Invoice QR receipts).
- **Android Jetpack Compose Client & Drop-In SDK (`android-client/`):**
  Open `android-client/` in Android Studio or build via:
  ```powershell
  cd android-client
  .\gradlew.bat :app:assembleDebug
  ```
  Contains `:cooper-pay-sdk` (`CooperPayClient`, `CooperPayCheckoutSheet`, ZXing `ZraSmartInvoiceReceiptCard`) and `:app` (Customer Checkout + Merchant Companion with Add Merchant, Wallets, Refunds, and ZRA QR receipts).


## Complete API Surface
1. **Onboarding, KYC & Multi-Account Credentials:** `/api/merchants/*`, `/api/compliance/*`, `/api/auth/*` (`public-key`, `secret-key`, `signing-key`, key rotation & revocation)
2. **Error Handling & Maintenance:** `/api/errors/catalog`, `/api/admin/maintenance` (`200`, `202`, `400`, `401`, `403`, `404`, `422`, `500`, `503`)
3. **Supported Countries:** `GET /api/countries`, `GET /api/countries/ZM`
4. **Balance Inquiry & Wallet Transfers:** `GET /data/wallet-balances`, `POST /data/wallet-transfers` (`MERCHANT_COLLECTION`, `MERCHANT_PAYOUT`, `SERVICE_PAYMENTS` with `available_balance`, `actual_balance`, `uncleared_balance`, `reserve_balance`)
5. **Payment Options (Providers):** `GET /data/payment-providers?currency=ZMW&transaction_type=COLLECTION`
6. **Collections (2-Step & 1-Step):** `POST /v1/collections/initialize`, `POST /v1/collections/confirm`, `GET /collections/{reference}`, `GET /complete-payment/{internal_reference}` (Hosted Card Checkout + signed `redirect_url`)
7. **Collect for Payment (ZRA / Government PRN):** `POST /v1/collections/collect-for-payment`, `GET /data/prn/{prn}` (pre-collection PRN validation + auto-settlement)
8. **Asynchronous Callbacks & Dual Signatures:** `GET /collections/callbacks`, `hmac-signature` (HMAC-SHA256) + `rsa-signature` (SHA256withRSA)
9. **Card Tokenization, Payment Intents, Capture/Void, Refunds & Idempotency:** `/api/payments/*`, `/api/webhooks/*`, `/api/sandbox/catalog`
10. **ZRA Smart Invoice (VSDC / OSCU) Fiscalization:** `POST /api/zra/device/initialize` (`selectInitInfo`), `GET /api/zra/device`, `POST /api/zra/invoices` (`saveSales`), `POST /api/zra/invoices/{cisInvcNo}/credit-note` (`rcptTyCd = R`), `GET /api/zra/invoices`, `POST /api/zra/invoices/retry-pending`, `GET /api/zra/tax-categories` (plus auto-fiscalization on captured payments, refunds & collections)

## Deploy to Google Cloud Run
```powershell
.\deploy-cloud-run.ps1 -ProjectId "YOUR_GCP_PROJECT_ID" -Region "africa-south1"
```
See **`docs/16-google-cloud-run-deployment.md`** for full Sandbox + Production (Cloud SQL PostgreSQL, Secret Manager & custom domain `api.cooperpay.co.zm`) instructions.

## Run Tests
Double-click **`test-cooper-pay-api.bat`**, or run:
```powershell
.\gradlew.bat test
```

## Documentation (`docs/`)
`01-introduction.md` through `16-google-cloud-run-deployment.md`.
