# Cooper Pay API — Introduction

The **Cooper Pay** platform is a universal payment gateway enabling Zambian businesses, e-commerce websites, mobile apps, SaaS platforms, and MDAs (Ministries, Departments, and Agencies) to process payments across multiple Zambian payment rails with built-in **ZRA Smart Invoice** fiscalization.

Welcome to the Cooper Pay API. This developer-friendly API enables merchants to integrate online and in-app collections in **Zambia (ZMW / USD)** across:

* **Mobile Money (Zambia)**: MTN MoMo ZM, Airtel Money ZM, and Zamtel Kwacha
* **Cards**: Visa and Mastercard
* **Bank Rails**: Zambian Bank Transfer / NFS (extensible)
* **ZRA Smart Invoice Ready**: Native support for ZRA VSDC/OSCU onboarding metadata (`tpin`, `bhfId`, `dvcSrlNo`) so payments can automatically trigger tax-compliant fiscal receipts.

---

## Platform Features

### Sandbox Environment

The Cooper Pay Sandbox is a full simulation environment allowing merchants and developers to integrate, test payment flows, verify webhook handling, and complete User Acceptance Testing (UAT) without touching live funds.

> **Smooth Sandbox-to-Production Migration:** Moving from Sandbox to Production only requires swapping your **API Base URL** and **Production Security Keys** once compliance approval is granted. All payload structures and workflows remain identical.

### Production Environment

Under the Production environment, real funds are collected from real customers. Before live credentials are issued, merchants must complete **Cooper Pay Compliance / KYC** verification and Sandbox UAT.

### Async Processing (Webhooks / IPN)

The Cooper Pay API is asynchronous: your application does not need to block on a single HTTP thread waiting for customer PIN approval. Final transaction statuses (and ZRA Smart Invoice receipt metadata when enabled) are delivered via signed **HTTPS POST callbacks/webhooks** to your merchant account's configured callback URL.

### Multi-Account Transparency

Cooper Pay supports multiple **Merchant Accounts** under one registered business (for example, *Mobile App*, *Web Store*, and *Retail POS* under one legal entity). Each account maintains its own:

* API keys (Sandbox & Production)
* Callback / Webhook URL
* ZRA Smart Invoice Branch ID (`bhfId`) & VSDC Device Serial (`dvcSrlNo`)
* Statements, balances, and transaction reports

---

## API Base URLs

| Environment | Base URL |
| :--- | :--- |
| **Sandbox** | `https://sandbox-api.cooperpay.co.zm` |
| **Production** | `https://api.cooperpay.co.zm` (credentials issued upon `APPROVED_LIVE`) |
| **Local Dev** | `http://localhost:8080` (Swagger UI at `http://localhost:8080/docs`) |

---

## API Versioning

Cooper Pay API versioning is enforced through a mandatory HTTP header on every `/api/*` request:

```http
x-api-version: 1
```

Requests missing `x-api-version` are rejected with HTTP `401 Unauthorized` (`MISSING_REQUIRED_HEADER`), and requests passing an unsupported version are rejected with HTTP `422 Unprocessable Entity` (`UNSUPPORTED_API_VERSION`).
