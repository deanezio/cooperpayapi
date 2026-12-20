# Cooper Pay — Collect for Payment (ZRA / Government PRN)

The **Collect for Payment** endpoint enables merchants and MDAs in Zambia to collect funds via Mobile Money or Card and automatically settle a **Payment Registration Number (PRN)** (such as Zambia Revenue Authority tax assessments or government agency bills).

---

## Endpoints
- **Collect & Settle PRN:** `POST https://sandbox-api.cooperpay.co.zm/v1/collections/collect-for-payment` *(or `/collections/collect-for-payment`)*
- **PRN Eligibility Lookup:** `GET https://sandbox-api.cooperpay.co.zm/data/prn/{prn}`

---

## Pre-Collection Validation Flow
1. Before attempting to debit the customer's Mobile Money wallet or Card, Cooper Pay validates the **`prn`**.
2. If the PRN is **invalid**, **expired**, or **already paid**:
   - **No funds are pulled from the customer.**
   - Cooper Pay immediately dispatches a signed **`payment.failed`** callback (`transaction_type: "SERVICE_PAYMENT"`, `account_number: "<prn>"`) to your account's `service_payment_notifications_url`.
3. If the PRN is **eligible**:
   - Cooper Pay collects funds from the customer and dispatches `transaction.completed` to your `callback_url`.
   - Cooper Pay automatically settles the PRN downstream and dispatches **`payment.completed`** (`transaction_type: "SERVICE_PAYMENT"`, `account_number: "<prn>"`, `transaction_status: "COMPLETED"`) to your `service_payment_notifications_url`.

---

## Example Request
```json
POST /v1/collections/collect-for-payment
Headers:
  public-key: cp_sbx_pk_cooperdemo000000000000000000000001
  Content-Type: application/json

{
  "prn": "2250000001301",
  "merchant_reference": "auto",
  "transaction_method": "MOBILE_MONEY",
  "currency": "ZMW",
  "amount": 250.0,
  "provider_code": "airtel_money_zm",
  "msisdn": "260971000001",
  "customer_name": "MULENGA BANDA",
  "charge_customer": false,
  "require_confirmation": false
}
```

### Sandbox PRN Test Rules
| PRN Pattern | Validation Status | Result |
| :--- | :--- | :--- |
| `2250000001301` or `ZRA2026001234` | `ELIGIBLE` | Collects funds & settles PRN (`payment.completed`) |
| Starts with `INV` or < 8 chars | `INVALID` | Immediate `payment.failed` before collection |
| Starts with `EXP` or ends with `999` | `EXPIRED` | Immediate `payment.failed` before collection |
| Starts with `PAID` or already paid | `ALREADY_PAID` | Immediate `payment.failed` before collection |
