# Cooper Pay — Payments API, Refunds, Webhooks & Android SDK

This guide covers the Cooper Pay payment processing lifecycle across the **Ktor Gateway API (`:gateway-api`)**, **Shared Contracts (`:shared`)**, **Android SDK (`:cooper-pay-sdk`)**, and **Merchant Demo App (`:app`)**.

---

## 1. Running the Local Gateway API

Start the Ktor server (defaults to H2 in PostgreSQL mode on port `8080`, or point `DATABASE_URL` to PostgreSQL via `docker-compose.yml`):

```bash
./gradlew :gateway-api:run
```

* **Swagger UI**: `http://localhost:8080/docs`
* **OpenAPI 3.0 Spec**: `http://localhost:8080/openapi.yaml`
* **Merchant Dashboard**: `http://localhost:8080/dashboard`
* **Health Check**: `http://localhost:8080/health`

In `SANDBOX` mode, a demo merchant (**Cooper Pay Sandbox Merchant**) is auto-seeded on startup:

| Credential | Sandbox Demo Value |
| :--- | :--- |
| `x-api-version` | `1` |
| `public-key` | `cp_sbx_pk_cooperdemo000000000000000000000001` |
| `secret-key` | `cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001` |
| `signing-key` | `cp_sbx_sig_cooperdemo00000000000000000000000000000000000001` |

---

## 2. Payment Processing Endpoints

All `/api/*` endpoints require `x-api-version: 1`.

| Method & Path | Auth Required | Purpose |
| :--- | :--- | :--- |
| `GET /api/sandbox/catalog` | None | Fetch deterministic test cards, mobile money numbers, and OTP/PIN codes |
| `POST /api/payments/tokens` | `public-key` | Tokenize Card, Mobile Money, Bank Transfer, or Digital Wallet |
| `POST /api/payments/intents` | `public-key` + `secret-key` | Create PaymentIntent (`AUTOMATIC` or `MANUAL` capture, supports `idempotency-key`) |
| `GET /api/payments/intents/{id}` | `secret-key` or `clientSecret` | Retrieve PaymentIntent status & ZRA Smart Invoice receipt |
| `POST /api/payments/intents/{id}/confirm` | `public-key` + `clientSecret` | Confirm PaymentIntent with token or inline method (`idempotency-key`) |
| `POST /api/payments/intents/{id}/complete-action` | `public-key` + `clientSecret` | Complete 3DS2 OTP, Mobile Money PIN prompt, or Bank Transfer settlement |
| `POST /api/payments/intents/{id}/capture` | `public-key` + `secret-key` | Full or partial capture of `REQUIRES_CAPTURE` authorization hold |
| `POST /api/payments/intents/{id}/cancel` | `public-key` + `secret-key` | Void an authorized hold or cancel an unconfirmed intent |
| `POST /api/payments/refunds` | `public-key` + `secret-key` | Full or partial refund with over-refund protection & ZRA Credit Note |
| `GET /api/payments/transactions` | `public-key` + `secret-key` | Unified transaction ledger + multi-currency volume stats |
| `POST /api/webhooks/endpoints` | `public-key` + `secret-key` | Register webhook endpoint & receive HMAC signing secret |
| `GET /api/webhooks/events` | `public-key` + `secret-key` | Inspect signed events & delivery attempts |
| `POST /api/webhooks/events/{id}/replay` | `public-key` + `secret-key` | Replay signed event delivery |

### Idempotency Keys
Pass `idempotency-key: <unique-key>` on `POST /api/payments/intents`, `/confirm`, `/capture`, or `/refunds`:
* Replaying the **same payload** returns the cached response with header `x-idempotent-replayed: true`.
* Reusing the same key with a **different payload** returns `409 Conflict` (`IDEMPOTENCY_CONFLICT`).

### Webhook Signature Verification
Every webhook payload is signed with HMAC-SHA256 in the `x-cooperpay-signature` header. Verify using `CooperPayWebhookSigner.verifySignature(rawBody, signingSecret, signatureHeader)`.

---

## 3. Sandbox Test Instruments

### Test Cards
| Scenario | Card Number | Expiry / CVC | Outcome |
| :--- | :--- | :--- | :--- |
| Visa Instant Approval | `4242 4242 4242 4242` | `12/30` / `424` | `SUCCEEDED` (or `REQUIRES_CAPTURE` in Manual mode) |
| Mastercard Instant Approval | `5555 5555 5555 4444` | `11/30` / `555` | `SUCCEEDED` |
| Amex Instant Approval | `3782 822463 10005` | `10/30` / `1234` | `SUCCEEDED` |
| Visa 3DS2 OTP Challenge | `4000 0025 0000 3155` | `12/30` / `315` | `REQUIRES_ACTION` — OTP `123456` passes, `000000` fails |
| Insufficient Funds | `4000 0000 0000 9995` | `12/30` / `995` | `FAILED` (`insufficient_funds`) |
| Card Declined | `4000 0000 0000 0002` | `12/30` / `002` | `FAILED` (`card_declined`) |
| Issuer Expired | `4000 0000 0000 0069` | `12/30` / `069` | `FAILED` (`expired_card`) |
| Suspected Fraud | `4000 0000 0000 0341` | `12/30` / `341` | `FAILED` (`suspected_fraud`) |

### Test Mobile Money Numbers (Zambia — `ZMW` only)
* `0961234567` (MTN MoMo ZM) or `0951234567` (Zamtel Kwacha) -> STK/USSD prompt (Sandbox PIN `1234` approves, `0000` cancels)
* `0971111111` (Airtel Money ZM) -> Instant approval (numbers ending in `1111`)
* `0969999999` -> Declined (`insufficient_funds`)
* `0970000000` -> Declined (`customer_canceled`)

---

## 4. Android SDK Drop-In Usage (`:cooper-pay-sdk`)

```kotlin
val cooperPay = CooperPayClient(
    CooperPayConfig(
        baseUrl = "http://10.0.2.2:8080", // or https://sandbox-api.cooperpay.co.zm
        publicKey = "cp_sbx_pk_...",
        transportMode = CooperPayTransportMode.HTTP_SERVER, // or LOCAL_SANDBOX
    )
)

// Inside your Jetpack Compose screen once your backend returns a PaymentIntentDto:
CooperPayCheckoutSheet(
    client = cooperPay,
    paymentIntent = paymentIntent,
    merchantDisplayName = "Cooper Pay Demo Store",
    onResult = { result ->
        when (result) {
            is CooperPayCheckoutResult.Succeeded -> { /* Fulfill order */ }
            is CooperPayCheckoutResult.Authorized -> { /* Funds held for manual capture */ }
            is CooperPayCheckoutResult.Failed -> { /* Show error */ }
            CooperPayCheckoutResult.Canceled -> { /* Dismissed */ }
        }
    }
)
```
