# Cooper Pay — Payment Options (Providers)

Before initiating any transaction request, merchants and client apps should retrieve the list of **Payment Options** enabled for their account to obtain each provider's `provider_code`, `transaction_method`, minimum/maximum transaction limits, daily limits, and supported phone/card `option_prefixes`.

---

## Endpoint

| Environment | URL |
| :--- | :--- |
| **Sandbox** | `GET https://sandbox-api.cooperpay.co.zm/data/payment-providers` |
| **Production** | `GET https://api.cooperpay.co.zm/data/payment-providers` |
| **Local Dev** | `GET http://localhost:8080/data/payment-providers` |

> Also available under the versioned Cooper Pay prefix: `GET /api/data/payment-providers` (with `x-api-version: 1`).

---

## Request Specification

### Query Parameters

| Name | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `currency` | `String` | **Yes** | The 3-character ISO currency code (e.g., `ZMW` or `USD`). |
| `transaction_type` | `String` | **Yes** | The transaction type. Allowed values: `COLLECTION` (and `DISBURSEMENT` when enabled on the merchant account). |
| `country` | `String` | Optional | ISO country code (defaults to the merchant account's country, `ZM`). |

### Headers

| Name | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `public-key` | `String` | **Yes** | The merchant account Public Key issued on Cooper Pay approval. |

---

## Example Request (Zambia — `ZMW` Collections)

```bash
curl -X GET "https://sandbox-api.cooperpay.co.zm/data/payment-providers?currency=ZMW&transaction_type=COLLECTION" \
  -H "public-key: cp_sbx_pk_cooperdemo000000000000000000000001"
```

---

## Example Responses

### `200 OK` — Returns the list of payment options matching the query

```json
{
  "status": "SUCCESS",
  "httpStatus": 200,
  "code": "200",
  "message": "Request completed successfully.",
  "retryable": false,
  "requestId": "9a1f2c3d-4e5f-6789-abcd-ef0123456789",
  "timestamp": "2026-12-17T10:00:00Z",
  "data": {
    "payment_providers": [
      {
        "provider_name": "MTN Mobile Money Zambia",
        "provider_code": "mtn_momo_zm",
        "transaction_method": "MOBILE_MONEY",
        "transaction_method_name": "Mobile Money",
        "transaction_type": "Collection",
        "transaction_currency": "ZMW",
        "min_amount": 1.0,
        "max_amount": 50000.0,
        "max_daily_amount": 150000.0,
        "is_active": true,
        "option_prefixes": ["96", "76"]
      },
      {
        "provider_name": "Airtel Money Zambia",
        "provider_code": "airtel_money_zm",
        "transaction_method": "MOBILE_MONEY",
        "transaction_method_name": "Mobile Money",
        "transaction_type": "Collection",
        "transaction_currency": "ZMW",
        "min_amount": 1.0,
        "max_amount": 50000.0,
        "max_daily_amount": 150000.0,
        "is_active": true,
        "option_prefixes": ["97", "77"]
      },
      {
        "provider_name": "Zamtel Kwacha",
        "provider_code": "zamtel_kwacha_zm",
        "transaction_method": "MOBILE_MONEY",
        "transaction_method_name": "Mobile Money",
        "transaction_type": "Collection",
        "transaction_currency": "ZMW",
        "min_amount": 1.0,
        "max_amount": 30000.0,
        "max_daily_amount": 100000.0,
        "is_active": true,
        "option_prefixes": ["95", "75"]
      },
      {
        "provider_name": "Visa Card",
        "provider_code": "visa_card",
        "transaction_method": "BANK_CARD",
        "transaction_method_name": "Bank Card",
        "transaction_type": "Collection",
        "transaction_currency": "ZMW",
        "min_amount": 5.0,
        "max_amount": 250000.0,
        "max_daily_amount": 1000000.0,
        "is_active": true,
        "option_prefixes": ["4"]
      },
      {
        "provider_name": "Mastercard",
        "provider_code": "mastercard",
        "transaction_method": "BANK_CARD",
        "transaction_method_name": "Bank Card",
        "transaction_type": "Collection",
        "transaction_currency": "ZMW",
        "min_amount": 5.0,
        "max_amount": 250000.0,
        "max_daily_amount": 1000000.0,
        "is_active": true,
        "option_prefixes": ["51", "52", "53", "54", "55"]
      }
    ]
  }
}
```

### `400 Bad Request` — Missing or malformed query parameters

```json
{
  "status": "ERROR",
  "httpStatus": 400,
  "code": "MISSING_REQUIRED_PARAMETERS",
  "message": "currency should not be empty",
  "retryable": false,
  "requestId": "9a1f2c3d-4e5f-6789-abcd-ef0123456789",
  "timestamp": "2026-12-17T10:00:00Z",
  "errors": [
    {
      "field": "currency",
      "code": "REQUIRED",
      "message": "currency should not be empty"
    }
  ]
}
```
