# Cooper Pay — Generate Secret Key (Merchant Dashboard)

This guide explains how to generate and safely store a new **Secret Key** from the **Cooper Pay Merchant Dashboard** (`http://localhost:8080/dashboard` in local development). Generating a new Secret Key keeps your **Public Key** and **Signing Key** unchanged while immediately invalidating any previous Secret Key.

> **Prerequisite:** You must be signed in to the Cooper Pay Merchant Dashboard with an approved merchant account (`SANDBOX_APPROVED` for Sandbox keys, `APPROVED_LIVE` for Production keys).

---

## Step-by-Step Walkthrough

1. **Click "Merchant Profile"** in the left navigation menu to list your registered Zambian business profiles (`GET /api/merchants`).
2. **Click the "Edit Pencil"** icon next to your Merchant Profile row (e.g., *Acme Commerce Zambia Limited*).
3. **From the Profile Details page, click the "Edit Pencil"** icon under **Merchant Accounts** for the specific account you want to manage (e.g., *Acme Mobile App* or *Acme Web Store*).
4. **On the Account Details page**, review your plain-text **Public Key**, **Signing Key**, **IP Whitelist**, **Callback URL**, **Service Payment Notifications URL**, and **ZRA Smart Invoice** settings, then click **"Generate New Secret Key"**.
5. **From the "Update Secret Key" popup dialog**, click **"Request New Secret Key"** (`POST /api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-secret-key`).
6. **Copy and securely store the displayed Secret Key**, then click the **"Close"** button.
   > **Warning:** *"Copy and safely store the Secret Key. You will not be able to access it again after closing this page!"*
7. **From the confirmation popup dialog**, click **"Close"** to confirm that you have safely saved the Secret Key. The plain-text Secret Key is permanently cleared from the screen.

---

## Account Details Configuration ("Apply Changes")

From the same **Account Details** screen, merchants can update account settings and click **"Apply Changes"** (`PATCH /api/merchants/{merchantId}/accounts/{accountId}`):

| Field | Description |
| :--- | :--- |
| `ipWhitelist` | Optional comma-separated IPv4/IPv6 addresses or CIDR blocks allowed to call server-to-server endpoints (e.g., `127.0.0.1, 41.72.99.0/24`). |
| `active` | Enables or temporarily disables transactions on this merchant account (`Yes` / `No`). |
| `approved` | Read-only compliance approval state (`Yes` once `SANDBOX_APPROVED` or `APPROVED_LIVE`). |
| `callbackUrl` | Primary HTTPS endpoint receiving asynchronous transaction status callbacks (signed via `signingKey`). |
| `servicePaymentNotificationsUrl` | Optional HTTPS endpoint for service/biller payment notifications. |
| `zraBranchId` / `zraDeviceSerialNo` / `smartInvoiceEnabled` | ZRA Smart Invoice VSDC configuration (`bhfId`, `dvcSrlNo`) for automatic fiscalization on this account. |
