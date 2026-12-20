# Cooper Pay — Generate New Keys (Merchant Dashboard)

This guide explains how to generate a **brand-new set of all three credentials** (**Public Key**, **Secret Key**, and **Signing Key**) from the **Cooper Pay Merchant Dashboard** (`http://localhost:8080/dashboard` in local development).

> **Important:** Generating a new set of keys **immediately revokes and overwrites** your previous `public-key`, `secret-key`, and `signing-key` for the selected environment (`SANDBOX` or `PRODUCTION`). Update your client integrations (e.g., *Mobile App*, *Web Store*, and backend servers) and webhook signature verifiers immediately after rotating.

---

## Step-by-Step Walkthrough

1. **Click "Merchant Profile"** in the left navigation menu (`GET /api/merchants`).
2. **Click the "Edit Pencil"** icon under **Merchant Profile** for your organization (e.g., *Acme Commerce Zambia Limited*).
3. **From the Profile Details page, click the "Edit Pencil"** icon under **Merchant Accounts** for the target account (e.g., *Acme Mobile App* or *Acme Web Store*).
4. **On the Account Details page, click the green "Generate New Keys"** button.
5. **From the "Generate Keys" dialog**, click **"Generate a set of New Keys"**, and confirm on the overwrite prompt:
   > *"You are about to generate a New Public Key, Signing Key, and Secret Key. Your previous keys will be overwritten. Proceed?"*
   This invokes `POST /api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-new-keys`.
6. **From the result dialog**, copy all three newly generated keys (**Public Key**, **Secret Key**, and **Signing Key** — or click **Copy All Keys**), then click **"Close, I have saved my Keys"** and confirm on the final safety prompt:
   > *"Confirm that you have saved the Secret Key safely. You will not be able to copy it after this action. Proceed?"*

---

## Programmatic API Alternatives

* **Dashboard Endpoint:** `POST /api/merchants/{merchantId}/accounts/{accountId}/credentials/generate-new-keys` (with `x-api-version: 1`)
* **Authenticated Server-to-Server Endpoint:** `POST /api/auth/keys/regenerate-all` (with `x-api-version: 1`, `public-key`, and `secret-key`)
