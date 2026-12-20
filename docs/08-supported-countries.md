# Cooper Pay — Supported Countries, Payment Methods & Currencies

The **Cooper Pay** platform supports payment methods, transaction types, and currencies tailored per country/region. **Merchant accounts are enabled strictly for what they request** (e.g., an account enabled only for `Mobile_Money` in `ZMW` will reject `Bank_Card` or `USD` requests with `403 METHOD_NOT_ENABLED_FOR_ACCOUNT`).

---

## Supported Countries

| Code | Name | Dial Code | Official Currency | Supported Currencies | Transaction Methods | Transaction Types | Tax Authority / Fiscalization |
| :---: | :--- | :---: | :---: | :---: | :--- | :--- | :--- |
| **`ZM`** | **Zambia** | `+260` | **`ZMW`** | `ZMW`, `USD` | **`Mobile_Money`**, **`Bank_Card`** | `COLLECTION`, `DISBURSEMENT`, `REFUND` | **ZRA Smart Invoice** (VSDC / OSCU) |

### Zambia (`ZM`) Provider Breakdown

| Transaction Method | Providers / Rails | Supported Currencies | Mobile Prefixes |
| :--- | :--- | :---: | :--- |
| **`Mobile_Money`** (`MOBILE_MONEY`) | **MTN MoMo Zambia** (`MTN_MOMO_ZM`) | `ZMW` | `096`, `076` |
| **`Mobile_Money`** (`MOBILE_MONEY`) | **Airtel Money Zambia** (`AIRTEL_MONEY_ZM`) | `ZMW` | `097`, `077` |
| **`Mobile_Money`** (`MOBILE_MONEY`) | **Zamtel Kwacha** (`ZAMTEL_KWACHA`) | `ZMW` | `095`, `075` |
| **`Bank_Card`** (`BANK_CARD`) | **Visa Card** (`VISA_CARD`), **Mastercard** (`MASTERCARD`) | `ZMW`, `USD` | N/A |

---

## API Endpoints

### 1. List All Supported Countries
```bash
curl -X GET "http://localhost:8080/api/countries" \
  -H "x-api-version: 1"
```

### 2. Get Country Details (`ZM`)
```bash
curl -X GET "http://localhost:8080/api/countries/ZM" \
  -H "x-api-version: 1"
```

### 3. Inspect Enabled Capabilities for an Authenticated Merchant Account
Client applications (mobile apps, e-commerce websites, and POS terminals) can call this endpoint using only `public-key` to dynamically render the exact payment methods and currencies enabled for that account:
```bash
curl -X GET "http://localhost:8080/api/auth/capabilities" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_..."
```
