# Cooper Pay — Deploying to Google Cloud Run

Cooper Pay is pre-configured for **Google Cloud Run** out of the box:
- Automatically binds to Google Cloud Run's injected `PORT` environment variable (`0.0.0.0:$PORT`)
- Supports **Cloud SQL for PostgreSQL** via the official `com.google.cloud.sql:postgres-socket-factory`
- Supports persistent **RSA-2048 Callback Signing Keys** via Google Secret Manager (`COOPER_PAY_RSA_PRIVATE_KEY_PEM`)
- Supports custom public URLs (`COOPER_PAY_PUBLIC_BASE_URL`) for hosted card checkout links & merchant onboarding responses
- Ships with a production multi-stage **JDK 21 / JRE 21 Alpine** `Dockerfile`, `.dockerignore`, `cloudbuild.yaml`, and PowerShell deploy script (`deploy-cloud-run.ps1`) in `C:\Users\GEZ-2\Documents\Cooper_Pay_API`

> **Recommended Region for Zambia:** **`africa-south1` (Johannesburg, South Africa)** gives the lowest latency for Zambian mobile money, card checkout, and ZRA VSDC traffic.

---

## Option A — Fast 2-Minute Sandbox Deploy (No Local Docker Needed)

Google Cloud Build compiles and containerizes Cooper Pay in the cloud straight from `C:\Users\GEZ-2\Documents\Cooper_Pay_API`.

1. **Install Google Cloud CLI (`gcloud`)** from [https://cloud.google.com/sdk/docs/install](https://cloud.google.com/sdk/docs/install) and sign in:
   ```powershell
   gcloud auth login
   ```
2. **Run the included deploy script** from `C:\Users\GEZ-2\Documents\Cooper_Pay_API`:
   ```powershell
   cd C:\Users\GEZ-2\Documents\Cooper_Pay_API
   .\deploy-cloud-run.ps1 -ProjectId "YOUR_GCP_PROJECT_ID" -Region "africa-south1"
   ```
3. Open the printed Cloud Run URLs in your browser:
   - **Merchant Dashboard:** `https://<service-url>.a.run.app/dashboard`
   - **Swagger API Docs:** `https://<service-url>.a.run.app/docs`
   - **Health Check:** `https://<service-url>.a.run.app/health`

*(Without Cloud SQL attached, Sandbox mode automatically uses a writable H2 database in `/tmp/cooper_pay_dev` with demo merchant data seeded. For persistent data across deploys/scale-to-zero, follow Option B below.)*

---

## Option B — Production Deploy with Cloud SQL (PostgreSQL) & Secret Manager

### 1. Create Cloud SQL for PostgreSQL
```powershell
gcloud services enable sqladmin.googleapis.com secretmanager.googleapis.com run.googleapis.com cloudbuild.googleapis.com

gcloud sql instances create cooper-pay-pg `
  --database-version=POSTGRES_16 `
  --tier=db-f1-micro `
  --region=africa-south1

gcloud sql databases create cooper_pay --instance=cooper-pay-pg
gcloud sql users create cooper_pay --instance=cooper-pay-pg --password="REPLACE_WITH_STRONG_DB_PASSWORD"
```

Get the Cloud SQL connection name (`PROJECT_ID:africa-south1:cooper-pay-pg`):
```powershell
gcloud sql instances describe cooper-pay-pg --format="value(connectionName)"
```

### 2. Store Production Secrets in Google Secret Manager
Generate a persistent RSA-2048 private key (PKCS#8 PEM) for callback signatures:
```powershell
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out cooperpay-rsa-private.pem
```

Upload all 3 production secrets to Secret Manager:
```powershell
"REPLACE_WITH_STRONG_DB_PASSWORD" | gcloud secrets create cooper-pay-db-password --data-file=-
"REPLACE_WITH_64_CHAR_ADMIN_KEY"  | gcloud secrets create cooper-pay-admin-key --data-file=-
gcloud secrets create cooper-pay-rsa-private-key --data-file=cooperpay-rsa-private.pem
```

Grant the Cloud Run service account access to read secrets & connect to Cloud SQL:
```powershell
$PROJECT_NUM = (gcloud projects describe YOUR_GCP_PROJECT_ID --format="value(projectNumber)").Trim()
$SA = "$PROJECT_NUM-compute@developer.gserviceaccount.com"

gcloud projects add-iam-policy-binding YOUR_GCP_PROJECT_ID --member="serviceAccount:$SA" --role="roles/cloudsql.client"
gcloud projects add-iam-policy-binding YOUR_GCP_PROJECT_ID --member="serviceAccount:$SA" --role="roles/secretmanager.secretAccessor"
```

### 3. Deploy Production Service to Cloud Run
```powershell
cd C:\Users\GEZ-2\Documents\Cooper_Pay_API

gcloud run deploy cooper-pay-api `
  --source . `
  --region africa-south1 `
  --platform managed `
  --allow-unauthenticated `
  --port 8080 `
  --memory 1Gi `
  --cpu 1 `
  --min-instances 1 `
  --max-instances 20 `
  --add-cloudsql-instances "YOUR_GCP_PROJECT_ID:africa-south1:cooper-pay-pg" `
  --set-env-vars "COOPER_PAY_ENV=PRODUCTION,COOPER_PAY_SEED_DEMO=false,CLOUD_SQL_CONNECTION_NAME=YOUR_GCP_PROJECT_ID:africa-south1:cooper-pay-pg,DATABASE_NAME=cooper_pay,DATABASE_USER=cooper_pay,COOPER_PAY_PUBLIC_BASE_URL=https://api.cooperpay.co.zm" `
  --set-secrets "DATABASE_PASSWORD=cooper-pay-db-password:latest,COOPER_PAY_ADMIN_API_KEY=cooper-pay-admin-key:latest,COOPER_PAY_RSA_PRIVATE_KEY_PEM=cooper-pay-rsa-private-key:latest"
```

---

## Option C — Zero-CLI Deploy Directly from GitHub (Google Cloud Console)

1. Push `C:\Users\GEZ-2\Documents\Cooper_Pay_API` to a private GitHub repository.
2. In **Google Cloud Console → Cloud Run → Create Service**:
   - Choose **"Continuously deploy from a repository (source or function)"**
   - Connect your GitHub repo and select **Build Type: Dockerfile** (`/Dockerfile`)
   - Region: **`africa-south1`**, Container port: **`8080`**, Authentication: **Allow unauthenticated invocations**
   - Under **Variables & Secrets**, set `COOPER_PAY_ENV`, Cloud SQL connection, and Secret Manager secrets.
3. Click **Create** — every `git push` to `main` automatically rebuilds and rolls out Cooper Pay with zero downtime!

---

## Map Your Custom Domain (`api.cooperpay.co.zm`)

1. In **Google Cloud Console → Cloud Run → Manage Custom Domains** (or Cloud Load Balancing):
   - Map `api.cooperpay.co.zm` → `cooper-pay-api` (Production)
   - Map `sandbox-api.cooperpay.co.zm` → `cooper-pay-sandbox` (Sandbox)
2. Add the DNS `CNAME` / `A` records shown by Google at your `.co.zm` domain registrar.
3. Google automatically provisions and renews managed **HTTPS TLS certificates**.

---

## Cloud Run Environment Variable Reference

| Variable | Required | Default | Description |
| :--- | :---: | :--- | :--- |
| `PORT` | Auto | `8080` | Injected automatically by Google Cloud Run |
| `COOPER_PAY_ENV` | Yes | `SANDBOX` | `SANDBOX` or `PRODUCTION` |
| `COOPER_PAY_PUBLIC_BASE_URL` | Recommended | Auto | Public URL (e.g. `https://api.cooperpay.co.zm` or `.a.run.app`) |
| `CLOUD_SQL_CONNECTION_NAME` | Prod | — | `PROJECT:REGION:INSTANCE` — auto-configures Cloud SQL Postgres socket |
| `DATABASE_NAME` | Prod | `cooper_pay` | PostgreSQL database name when using `CLOUD_SQL_CONNECTION_NAME` |
| `DATABASE_URL` | Alt | Auto | Explicit JDBC URL (overrides `CLOUD_SQL_CONNECTION_NAME` if set) |
| `DATABASE_USER` | Prod | `cooper_pay` | PostgreSQL username |
| `DATABASE_PASSWORD` | Prod (Secret) | — | PostgreSQL password from Secret Manager |
| `COOPER_PAY_ADMIN_API_KEY` | Prod (Secret) | Dev key | Admin compliance API key (`x-admin-api-key`) |
| `COOPER_PAY_RSA_PRIVATE_KEY_PEM` | Prod (Secret) | Ephemeral | Persistent PKCS#8 RSA-2048 private key PEM for callback signatures |
| `COOPER_PAY_SEED_DEMO` | No | `true` in Sandbox | Set `false` in Production |
