# Cooper Pay — ZRA Smart Invoice (VSDC / OSCU) Integration

Cooper Pay includes a built-in **Zambia Revenue Authority (ZRA) Smart Invoice VSDC/OSCU Fiscalization Engine** supporting both:
- **`SANDBOX_SIMULATOR`** — Local ZRA VSDC protocol simulator implementing `/initializer/selectInitInfo` and `/trnsSales/saveSales` for zero-setup development & testing.
- **`LIVE_VSDC_HTTP`** — Direct HTTP JSON transmission to your certified ZRA VSDC/OSCU instance (e.g., `http://localhost:8088/zra-vsdc` or your production VSDC host).

---

## Automatic Fiscalization on Every Payment & Refund
When a merchant account has `smartInvoiceEnabled = true`:
1. **Payments & Collections (`SUCCEEDED` / `COMPLETED`)** automatically build a compliant ZRA `saveSales` payload (`rcptTyCd = "S"`), calculate exact 16% Zambian VAT (`A`) or Exempt (`D`) split using `BigDecimal`, submit to VSDC, store the signed receipt in `zra_fiscal_invoices`, and return `rcptNo`, `sdcId`, `mrcNo`, `intrlData`, `rcptSign`, `vsdcRcptPbctDate`, and `qrCodeUrl` on `zraFiscalReceipt`.
2. **Refunds** automatically issue a linked **ZRA Credit Note** (`rcptTyCd = "R"`, `orgInvcNo` linked to the original invoice, `rfdRsnCd = "06"`).
3. **Offline Resilience:** If the ZRA VSDC server is temporarily unreachable, the customer's payment **never fails** — Cooper Pay stores the exact signed-ready payload in `zra_fiscal_invoices` with `fiscalStatus = "PENDING_RETRY"` so it can be flushed via `POST /api/zra/invoices/retry-pending`.

---

## ZRA Smart Invoice Endpoints

| Method & Path | Auth | Purpose |
| :--- | :--- | :--- |
| `GET /api/zra/tax-categories` | None | Official ZRA VAT categories (`A` 16%, `B`, `C1`–`C3`, `D`, `E`, `RVAT`), payment & credit note codes |
| `POST /api/zra/device/initialize` | `public-key` + `secret-key` | Initialize branch VSDC device (`selectInitInfo`), store `cmcKey`, `sdcId`, `mrcNo`, choose `SANDBOX_SIMULATOR` or `LIVE_VSDC_HTTP` |
| `GET /api/zra/device` | `public-key` + `secret-key` | Inspect branch VSDC status, `lastInvcNo`, and `lastRcptNo` |
| `POST /api/zra/invoices` | `public-key` + `secret-key` | Manually fiscalize a multi-line-item ZRA Sales Invoice (`saveSales`) |
| `POST /api/zra/invoices/{cisInvcNo}/credit-note` | `public-key` + `secret-key` | Issue a linked ZRA Credit Note (`rcptTyCd = "R"`) |
| `GET /api/zra/invoices` | `public-key` + `secret-key` | List fiscalized & `PENDING_RETRY` invoices/credit notes |
| `GET /api/zra/invoices/{cisInvcNo}` | `public-key` + `secret-key` | Inspect a single invoice including raw `vsdcRequestJson` & `vsdcResponseJson` |
| `POST /api/zra/invoices/retry-pending` | `public-key` + `secret-key` | Re-submit all `PENDING_RETRY` offline invoices to VSDC |

---

## Switching to a Live ZRA VSDC Server

```bash
curl -X POST "http://localhost:8080/api/zra/device/initialize" \
  -H "x-api-version: 1" \
  -H "public-key: cp_sbx_pk_cooperdemo000000000000000000000001" \
  -H "secret-key: cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001" \
  -H "Content-Type: application/json" \
  -d '{
    "bhfId": "000",
    "dvcSrlNo": "YOUR-CERTIFIED-ZRA-DEVICE-SERIAL",
    "vsdcBaseUrl": "http://localhost:8088/zra-vsdc",
    "vsdcMode": "LIVE_VSDC_HTTP"
  }'
```
