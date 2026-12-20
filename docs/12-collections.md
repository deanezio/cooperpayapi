# Cooper Pay — Collections (Mobile Money & Card)

Cooper Pay Collections supports both the **2-step workflow** (`initialize` → `confirm`) and the **1-step workflow** (`require_confirmation: false`) across Zambian Mobile Money (`mtn_momo_zm`, `airtel_money_zm`, `zamtel_kwacha_zm`) and Cards (`visa_card`, `mastercard`).

---

## Endpoints

| Step | Sandbox URL | Auth Header |
| :--- | :--- | :--- |
| **Step 1 — Initialize** | `POST https://sandbox-api.cooperpay.co.zm/v1/collections/initialize` *(or `/collections/initialize`)* | `public-key` |
| **Step 2 — Confirm** | `POST https://sandbox-api.cooperpay.co.zm/v1/collections/confirm` *(or `/collections/confirm`)* | `public-key` |
| **Hosted Card Page** | `GET /complete-payment/{internal_reference}` | Public (customer redirect) |
| **Inspect Status** | `GET /collections/{internal_reference}` | `public-key` + `secret-key` |

---

## Step 1: Initialize Collection (`202 Accepted`)

### Mobile Money Example (`ZMW`, 2-step)
```json
POST /v1/collections/initialize
Headers:
  public-key: cp_sbx_pk_cooperdemo000000000000000000000001
  Content-Type: application/json

{
  "merchant_reference": "auto",
  "transaction_method": "MOBILE_MONEY",
  "currency": "ZMW",
  "amount": 400.0,
  "provider_code": "mtn_momo_zm",
  "msisdn": "260961000001",
  "customer_name": "CHANDA MWANSA",
  "customer_email": "chanda@example.com",
  "description": "Order #CP-2026-01",
  "charge_customer": false,
  "require_confirmation": true
}
```

### `202 Accepted` Acknowledgment
```json
{
  "status": "ACCEPTED",
  "httpStatus": 202,
  "code": "202",
  "message": "Request Accepted",
  "data": {
    "internal_reference": "COOPAY8VWGJNQ83QFAMK",
    "merchant_reference": "MCTREF4DRQGLN9RZVCYH",
    "transaction_status": "PENDING",
    "request_amount": 400.0,
    "transaction_charge": 12.0,
    "transaction_amount": 400.0,
    "total_credit": 388.0,
    "charge_customer": false
  }
}
```

Simultaneously, Cooper Pay sends a signed **`transaction.charges`** webhook to your merchant account's `callback_url`.

---

## Step 2: Confirm Collection (`202 Accepted`)

```json
POST /v1/collections/confirm
Headers:
  public-key: cp_sbx_pk_cooperdemo000000000000000000000001
  Content-Type: application/json

{
  "internal_reference": "COOPAY8VWGJNQ83QFAMK"
}
```

* **Mobile Money:** Triggers handset PIN prompt. Upon completion, credits `MERCHANT_COLLECTION` wallet with `total_credit` and fires **`transaction.completed`** (or `transaction.failed` / `transaction.cancelled`).
* **Card (`BANK_CARD` / `CARD`):** Returns `payment_url` (e.g., `http://localhost:8080/complete-payment/COOPAY...`). Redirect the customer there; after completion, Cooper Pay credits `MERCHANT_COLLECTION` (90% `available_balance` + 10% `reserve_balance`), fires the callback, and redirects the customer to your `redirect_url` with signed query parameters (`merchant_reference`, `internal_reference`, `transaction_status`, `hmac_signature`, `rsa_signature`).

### Sandbox Mobile Money Test MSISDNs
| MSISDN Ending | Outcome | Callback Event |
| :--- | :--- | :--- |
| Any valid prefix (e.g., `260961000001`, `260971234567`) | `COMPLETED` | `transaction.completed` |
| Ends with `0002` or `9999` (e.g., `260961000002`) | `FAILED` (`Balance Insufficient for the transaction`) | `transaction.failed` |
| Ends with `0000` (e.g., `260971000000`) | `CANCELLED` (`Customer cancelled the Mobile Money prompt`) | `transaction.cancelled` |
