# Cooper Pay — Error Handling

The **Cooper Pay API** uses standard HTTP status codes together with a consistent JSON response envelope to indicate the success or failure of every API request.

## Summary

* **Codes in the `2XX` range** mean that the API request was processed or accepted successfully.
* **Codes in the `4XX` range** mean that something was wrong with the request you sent — for example, missing required parameters or headers, wrong Public/Secret Key, insufficient permissions, or invalid Zambian TPIN/phone/ZRA values.
* **Codes in the `5XX` range** indicate an error on Cooper Pay's servers or temporary maintenance/provider unavailability. These responses mark `"retryable": true`.

---

## Common HTTP Codes

| Code | Status | Description | Retryable |
| :--- | :--- | :--- | :---: |
| **200** | OK | Request was successful. | No |
| **202** | Accepted | Request has been accepted and acknowledged. Cooper Pay will process it asynchronously (e.g., Mobile Money prompt, Card charge, or ZRA Smart Invoice submission) and notify you of the final status via callback/webhook. | No |
| **400** | Bad Request | Malformed JSON request or missing required parameters. | No |
| **401** | Unauthorized | Missing required headers (e.g. `x-api-version`, `x-admin-api-key`, auth headers) or wrong Public/Secret Key. | No |
| **403** | Forbidden | You are trying to access a resource or perform an operation for which you do not have proper access rights (e.g., requesting Production keys before `APPROVED_LIVE`). | No |
| **404** | Not Found | You are trying to access a resource or endpoint that does not exist. | No |
| **422** | Unprocessable Entity | You provided all the required parameters, but one or more values are not proper for the request (e.g., invalid 10-digit ZRA TPIN, non-Zambian phone number, unsupported `x-api-version`, or incomplete KYC for Production). | No |
| **500** | Internal Server Error | We had a glitch on our servers. Retry the request shortly or contact `support@cooperpay.co.zm` with the `requestId`. | Yes |
| **503** | Service Unavailable | Cooper Pay is temporarily offline for maintenance (or a database/upstream rail is temporarily unavailable). Respect the `Retry-After` response header and try again later. | Yes |

---

## Standard Error Response Envelope

Every `4XX` and `5XX` response (including unmatched routes and malformed JSON payloads) uses the same structured format:

```json
{
  "status": "ERROR",
  "httpStatus": 422,
  "code": "UNPROCESSABLE_ENTITY",
  "message": "Merchant registration failed: all required parameters were provided, but one or more values are invalid.",
  "retryable": false,
  "requestId": "7e11f2b0-9c44-4d89-93a1-4b2ce69b7520",
  "timestamp": "2026-12-16T20:05:14.120Z",
  "errors": [
    {
      "field": "zraTpin",
      "code": "INVALID_TPIN",
      "message": "ZRA TPIN must be exactly 10 numeric digits."
    },
    {
      "field": "contactPhone",
      "code": "INVALID_ZAMBIAN_PHONE",
      "message": "Provide a valid Zambian mobile number (MTN, Airtel, or Zamtel, e.g. +260971234567 or 0961234567)."
    }
  ]
}
```

### Example: `401 Unauthorized` (Missing Required Header)
```json
{
  "status": "ERROR",
  "httpStatus": 401,
  "code": "MISSING_REQUIRED_HEADER",
  "message": "Unauthorized: mandatory header 'x-api-version' is missing. Accepted value: '1'.",
  "retryable": false,
  "requestId": "c394d4c6-21ab-42bb-b2f5-f3f4a1cf0119",
  "timestamp": "2026-12-16T20:05:22.410Z",
  "errors": [
    {
      "field": "x-api-version",
      "code": "REQUIRED_HEADER",
      "message": "Provide header x-api-version: 1"
    }
  ]
}
```

### Example: `503 Service Unavailable` (Scheduled Maintenance)
Response includes `Retry-After: 300`:
```json
{
  "status": "ERROR",
  "httpStatus": 503,
  "code": "MAINTENANCE_MODE",
  "message": "Cooper Pay is temporarily offline for scheduled maintenance. Please try again later.",
  "retryable": true,
  "requestId": "f19d0f2a-43bb-4b88-8b2f-b9c6e1b85021",
  "timestamp": "2026-12-16T20:06:00.000Z",
  "errors": []
}
```

---

## Live Error Catalog & Maintenance Endpoints

* **`GET /api/errors/catalog`** (requires `x-api-version: 1`) — Returns the complete machine-readable list of Cooper Pay HTTP status codes and domain error codes.
* **`GET /api/admin/maintenance`** & **`POST /api/admin/maintenance`** (requires `x-api-version: 1` and `x-admin-api-key`) — Allows Cooper Pay operations to inspect or toggle Maintenance Mode (`503 Service Unavailable`) cleanly without restarting the gateway.
