# Cooper Pay — Balance Inquiry

With the **Balance Inquiry** utility, Cooper Pay merchants can check the real-time balance(s) across the different currencies (`ZMW`, `USD`) and wallet types held by their merchant account.

---

## Endpoint

| Environment | URL |
| :--- | :--- |
| **Sandbox** | `GET https://sandbox-api.cooperpay.co.zm/data/wallet-balances` |
| **Production** | `GET https://api.cooperpay.co.zm/data/wallet-balances` |
| **Local Dev** | `GET http://localhost:8080/data/wallet-balances` |

> Also available under the versioned Cooper Pay prefix: `GET /api/data/wallet-balances` (with `x-api-version: 1`).

---

## Wallet Types

| Wallet Type | Description |
| :--- | :--- |
| `MERCHANT_COLLECTION` | Holds funds accumulated from customer collections for a specific currency. Funds directly deposited into the merchant account for a given currency live in a wallet of this type. |
| `MERCHANT_PAYOUT` | Holds all funds the merchant account designates for disbursements/payouts. Merchants provision funds here by transferring from `MERCHANT_COLLECTION`. |
| `SERVICE_PAYMENTS` | Holds all funds the merchant account designates for service payments (e.g., ZRA PRN & bill payments). Merchants provision funds here by transferring from `MERCHANT_COLLECTION`. |

---

## Balance Descriptions

| Balance Name | Description |
| :--- | :--- |
| `available_balance` | The amount/balance available for use — what the merchant account has access to for disbursements, transfers, and platform operations. |
| `actual_balance` | The total balance of a given currency for that merchant account wallet: `available_balance + uncleared_balance + reserve_balance`. |
| `uncleared_balance` | The amount yet to be made available to the merchant account for use (e.g., manual-capture authorization holds or pending settlements). |
| `reserve_balance` | Accumulated rolling reserve amounts held for payment options where a rolling reserve applies (e.g., 10% rolling reserve on captured Card transactions). |

---

## Request Specification

### Query Parameters

| Name | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `currency` | `String` | Optional | The currency whose balances should be retrieved (e.g., `ZMW` or `USD`). Omit to retrieve all enabled currencies. |
| `wallet_type` | `String` | Optional | Filter by a specific wallet type (`MERCHANT_COLLECTION`, `MERCHANT_PAYOUT`, or `SERVICE_PAYMENTS`). |

### Headers

| Name | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `public-key` | `String` | **Yes** | The merchant account Public Key issued on Cooper Pay approval. |
| `secret-key` | `String` | **Yes** | The merchant account Secret Key issued on Cooper Pay approval. |

---

## Example Request

```bash
curl -X GET "https://sandbox-api.cooperpay.co.zm/data/wallet-balances?currency=ZMW" \
  -H "public-key: cp_sbx_pk_cooperdemo000000000000000000000001" \
  -H "secret-key: cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001"
```

---

## Example Responses

### `200 OK` — Returns array of wallet balances based on the currency

```json
{
  "status": "SUCCESS",
  "httpStatus": 200,
  "code": "200",
  "message": "Request completed successfully.",
  "retryable": false,
  "requestId": "c1f8a92b-7e1b-44df-9540-9768d801b102",
  "timestamp": "2026-12-17T08:00:00Z",
  "data": {
    "merchant_wallets": [
      {
        "available_balance": 40000.0,
        "actual_balance": 47500.0,
        "currency": "ZMW",
        "uncleared_balance": 5000.0,
        "reserve_balance": 2500.0,
        "wallet_type": "MERCHANT_COLLECTION"
      },
      {
        "available_balance": 15000.0,
        "actual_balance": 15000.0,
        "currency": "ZMW",
        "uncleared_balance": 0.0,
        "reserve_balance": 0.0,
        "wallet_type": "MERCHANT_PAYOUT"
      },
      {
        "available_balance": 7500.0,
        "actual_balance": 7500.0,
        "currency": "ZMW",
        "uncleared_balance": 0.0,
        "reserve_balance": 0.0,
        "wallet_type": "SERVICE_PAYMENTS"
      }
    ]
  }
}
```

### `401 Unauthorized`
Returned when `public-key` or `secret-key` is missing, invalid, or revoked.

### `422 Unprocessable Entity`
Returned when `currency` is unsupported/not enabled for the merchant account or `wallet_type` is invalid.

---

## Provisioning Payout / Service Payment Wallets

Merchants can move available funds from `MERCHANT_COLLECTION` into `MERCHANT_PAYOUT` or `SERVICE_PAYMENTS`:

```bash
curl -X POST "https://sandbox-api.cooperpay.co.zm/data/wallet-transfers" \
  -H "Content-Type: application/json" \
  -H "public-key: cp_sbx_pk_cooperdemo000000000000000000000001" \
  -H "secret-key: cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001" \
  -d '{
    "currency": "ZMW",
    "source_wallet_type": "MERCHANT_COLLECTION",
    "destination_wallet_type": "MERCHANT_PAYOUT",
    "amount_minor": 500000,
    "reference": "Provision supplier payouts"
  }'
```
