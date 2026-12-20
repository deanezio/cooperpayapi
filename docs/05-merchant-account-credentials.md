# Cooper Pay — Merchant Account Credentials

For every approved **Cooper Pay** merchant account (such as a *Mobile App*, *Web Store*, or *Retail POS* account), a set of **three credentials** is automatically generated and securely stored on the account record.

---

## The Three Merchant Account Credentials

| Credential | Visibility in Dashboard | Purpose | Prefix |
| :--- | :--- | :--- | :--- |
| **Public Key** (`public-key`) | Plain text | Mandatory header sent on merchant API requests. | `cp_sbx_pk_...` / `cp_live_pk_...` |
| **Signing Key** (`signing-key`) | Plain text | Randomly generated key used to generate & verify **HMAC-SHA256** callback signatures (`x-cooperpay-signature`). | `cp_sbx_sig_...` / `cp_live_sig_...` |
| **Secret Key** (`secret-key`) | **Never stored in plain text** (strongly hashed via salted PBKDF2-HMAC-SHA256) | Required header for sensitive server-to-server operations. Cooper Pay admins **never** see the plain-text secret key. | `cp_sbx_sk_...` / `cp_live_sk_...` |

### Why Must Merchants Generate Their Own Secret Key?

When Cooper Pay admins approve a merchant account (`SANDBOX_APPROVED` or `APPROVED_LIVE`), all three values are generated and persisted automatically — with `secret-key` stored strictly as a salted cryptographic hash (`PBKDF2-HMAC-SHA256`). Because the Cooper Pay team never views plain-text secret keys, merchants use **Generate Secret Key** from their Merchant Dashboard (or API) to temporarily view a fresh plain-text `secret-key` **once** and store it safely in their backend secrets manager.

---

## Credential Rotation Scenarios

Merchants retain full self-service control over credential rotation without needing Cooper Pay support:

| User Scenario | Action / Endpoint |
| :--- | :--- |
| **If you wish to generate only the secret key and the other keys (`public-key` & `signing-key`) remain the same** | **Generate Secret Key**: `POST /api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-secret-key` (or authenticated `POST /api/auth/secret-key/regenerate`) |
| **If you wish to generate a fresh set of credentials and replace all existing ones (`public-key`, `signing-key`, & `secret-key`)** | **Generate New Keys**: `POST /api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-new-keys` (or authenticated `POST /api/auth/keys/regenerate-all`) |

> **Security Recommendation:** Cooper Pay strongly recommends routine rotation of your credentials as a security measure — especially when integration work is outsourced to external developers or agencies.

---

## API Examples

### 1. View Account Credentials (Plain-Text Public Key & Signing Key)
```bash
curl -X GET "http://localhost:8080/api/merchants/{merchantId}/accounts/{accountId}/credentials" \
  -H "x-api-version: 1"
```

### 2. Generate Secret Key Only (Keeps Public Key & Signing Key Unchanged)
```bash
curl -X POST "http://localhost:8080/api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-secret-key" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -d '{ "environment": "SANDBOX" }'
```

### 3. Generate New Keys (Replaces Public Key, Signing Key, and Secret Key)
```bash
curl -X POST "http://localhost:8080/api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-new-keys" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -d '{ "environment": "SANDBOX", "label": "Post-agency handover rotation" }'
```

---

## Verifying Callback Signatures with `signingKey`

Every asynchronous callback sent by Cooper Pay is signed with **HMAC-SHA256** using your account's `signingKey` in the `x-cooperpay-signature` header. Kotlin/Android/JVM backends can verify callbacks directly with `CooperPayWebhookSigner` from `:shared`:

```kotlin
val isAuthentic = CooperPayWebhookSigner.verifySignature(
    rawPayload = requestBodyString,
    signingKey = merchantAccountSigningKey,
    providedSignatureHex = request.headers["x-cooperpay-signature"].orEmpty(),
)
```
