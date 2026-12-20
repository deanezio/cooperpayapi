# Cooper Pay — Authentication

The **Cooper Pay API** uses a key pair (**Public Key** and **Secret Key**) per merchant account for authentication. To make an authenticated request to the Cooper Pay API, pass the custom headers described below.

---

## Obtain the Keys

Your **Public Key** and **Secret Key** are issued per merchant account upon Cooper Pay compliance approval (`SANDBOX_APPROVED` for Sandbox UAT, `APPROVED_LIVE` for Production) and can be managed from the Cooper Pay Merchant Dashboard or via the credential provisioning endpoints.

| Environment | Public Key Prefix | Secret Key Prefix |
| :--- | :--- | :--- |
| **Sandbox** | `cp_sbx_pk_...` | `cp_sbx_sk_...` |
| **Production** | `cp_live_pk_...` | `cp_live_sk_...` |

> **Security Notice:** Store your `secret-key` securely on your backend server only — never embed `secret-key` inside mobile apps (such as an Android APK) or browser JavaScript. Only `public-key` should be used on client-side apps when needed. If your keys are compromised, revoke them immediately via the API/dashboard or contact **[support@cooperpay.co.zm](mailto:support@cooperpay.co.zm)**. You can also regenerate your `secret-key` at any time without changing your `public-key`.

> **Environment Isolation:** Sandbox keys (`cp_sbx_*`) are rejected on the Production endpoint, and Production keys (`cp_live_*`) are rejected on the Sandbox endpoint with `401 Unauthorized` (`ENVIRONMENT_KEY_MISMATCH`).

---

## Request Headers

For most merchant API requests, only the **`public-key`** header is required. Sensitive server-to-server operations (such as secret-key regeneration, key revocation, payouts, refunds, and account configuration) also require the **`secret-key`** header.

| Header Name | Value | Required |
| :--- | :--- | :---: |
| `Content-Type` | `application/json` | **YES** |
| `x-api-version` | `1` | **YES** |
| `public-key` | The Public Key for the target merchant account | **YES** |
| `secret-key` | The Secret Key for the target merchant account (required for sensitive operations) | **NO** |

---

## Authentication Endpoints

### 1. Verify Public Key (and Optional Secret Key)
```bash
curl -X GET "http://localhost:8080/api/auth/verify" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_..."
```
Returns the authenticated merchant account context, including `authLevel` (`PUBLIC_KEY` or `PUBLIC_AND_SECRET_KEY`), `accountCode`, `settlementCurrency`, and **ZRA Smart Invoice** metadata (`zraTpin`, `zraBranchId`, `zraSmartInvoiceEnabled`).

### 2. Verify Both Public Key & Secret Key (Backend Health Check)
```bash
curl -X GET "http://localhost:8080/api/auth/verify/secret" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_..." \
  -H "secret-key: cp_sbx_sk_..."
```

### 3. Regenerate Secret Key (Keeps Public Key Unchanged)
Immediately invalidates the old `secret-key` and returns a brand-new `secretKey` once:
```bash
curl -X POST "http://localhost:8080/api/auth/secret-key/regenerate" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_..." \
  -H "secret-key: cp_sbx_sk_..."
```

### 4. Revoke Compromised Key Pair
Merchant self-service revocation (requires both keys):
```bash
curl -X POST "http://localhost:8080/api/auth/keys/revoke" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_..." \
  -H "secret-key: cp_sbx_sk_..." \
  -d '{"reason": "Key exposed in CI logs"}'
```
Cooper Pay Compliance emergency revocation (if the merchant lost their secret key):
```bash
curl -X POST "http://localhost:8080/api/compliance/credentials/{credentialIdOrPublicKey}/revoke" \
  -H "Content-Type: application/json" \
  -H "x-api-version: 1" \
  -H "x-admin-api-key: <admin-key>" \
  -d '{"reason": "Merchant reported compromise"}'
```
