# Cooper Pay — Asynchronous Callbacks & Dual Signature Verification

Cooper Pay delivers final transaction and PRN service payment statuses asynchronously via **HTTP POST** JSON callbacks to your merchant account's configured `callback_url` and `service_payment_notifications_url`.

Your endpoint should acknowledge receipt with **HTTP `200 OK`**. Non-200 responses are retried automatically.

---

## Callback Event Types

| Event | Route | Description |
| :--- | :--- | :--- |
| `transaction.charges` | `callback_url` | Dispatched after Step 1 (`initialize`) with computed `transaction_charge` and `total_credit` |
| `transaction.completed` | `callback_url` | Collection succeeded and credited `MERCHANT_COLLECTION` wallet |
| `transaction.failed` | `callback_url` | Collection failed (e.g., insufficient Mobile Money balance or declined card) |
| `transaction.cancelled` | `callback_url` | Customer cancelled the prompt or hosted card checkout |
| `payment.completed` | `service_payment_notifications_url` | PRN service payment settled (`transaction_type = "SERVICE_PAYMENT"`, `account_number = "<prn>"`) |
| `payment.failed` | `service_payment_notifications_url` | PRN validation failed (invalid / expired / already paid) before collection |

---

## Dual Cryptographic Signatures

Every callback POST request includes **both** verification headers:
- `hmac-signature`: HMAC-SHA256 hex digest signed with your merchant account's **`signingKey`**
- `rsa-signature`: SHA256withRSA Base64 signature signed with Cooper Pay's RSA-2048 private key

### 1. Canonical Signing String (Callbacks)
```text
event:merchant_reference:internal_reference:transaction_type:transaction_status
```
Example:
```text
transaction.completed:MCTREF4DRQGLN9RZVCYH:COOPAY8VWGJNQ83QFAMK:COLLECTION:COMPLETED
```

### 2. Canonical Signing String (Card Redirect Query Parameters)
When a card customer returns to your `redirect_url`:
```text
https://yourdomain.com/return?merchant_reference=...&internal_reference=...&transaction_status=COMPLETED&hmac_signature=...&rsa_signature=...
```
Canonical string:
```text
merchant_reference:internal_reference:transaction_status
```

### 3. Download Cooper Pay RSA Public Key (`.pem`)
- **Sandbox:** `GET https://sandbox-api.cooperpay.co.zm/keys/cooperpay-sandbox.public.key.pem`
- **Production:** `GET https://api.cooperpay.co.zm/keys/cooperpay-prod.public.key.pem`

### 4. Inspect Callback Dispatch History
```bash
curl -X GET "http://localhost:8080/collections/callbacks?internal_reference=COOPAY..." \
  -H "public-key: cp_sbx_pk_cooperdemo000000000000000000000001" \
  -H "secret-key: cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001"
```
