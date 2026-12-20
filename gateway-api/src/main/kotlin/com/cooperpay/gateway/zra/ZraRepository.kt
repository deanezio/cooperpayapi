package com.cooperpay.gateway.zra

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.shared.ZraBranchDeviceDto
import com.cooperpay.shared.ZraFiscalInvoiceDto
import com.cooperpay.shared.ZraFiscalStatus
import com.cooperpay.shared.ZraVsdcMode
import java.sql.ResultSet
import java.time.Instant

data class StoredZraDevice(
    val accountId: String,
    val merchantId: String,
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
    val vsdcMode: ZraVsdcMode,
    val vsdcBaseUrl: String,
    val sdcId: String?,
    val mrcNo: String?,
    val cmcKey: String?,
    val lastInvcNo: Long,
    val lastRcptNo: Long,
    val initialized: Boolean,
    val initializedAt: String?,
    val updatedAt: String,
) {
    fun toDto(): ZraBranchDeviceDto = ZraBranchDeviceDto(
        accountId = accountId,
        merchantId = merchantId,
        tpin = tpin,
        bhfId = bhfId,
        dvcSrlNo = dvcSrlNo,
        vsdcMode = vsdcMode,
        vsdcBaseUrl = vsdcBaseUrl,
        sdcId = sdcId,
        mrcNo = mrcNo,
        cmcKeyMasked = cmcKey?.let { key ->
            if (key.length <= 8) "****" else "${key.take(6)}••••${key.takeLast(4)}"
        },
        initialized = initialized,
        lastInvcNo = lastInvcNo,
        lastRcptNo = lastRcptNo,
        initializedAt = initializedAt,
        updatedAt = updatedAt,
    )
}

data class MerchantZraAccountSettings(
    val merchantId: String,
    val accountId: String,
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
    val vatRegistered: Boolean,
    val smartInvoiceEnabled: Boolean,
    val vsdcBaseUrl: String,
)

class ZraRepository(private val databaseFactory: DatabaseFactory) {

    fun loadMerchantZraSettings(accountId: String): MerchantZraAccountSettings? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT ma.id AS account_id, ma.merchant_id, m.zra_tpin, ma.zra_branch_id,
                       COALESCE(ma.zra_device_serial_no, m.zra_dvc_srl_no, 'ZRA-VSDC-DEFAULT') AS dvc_srl_no,
                       m.zra_vat_registered, ma.smart_invoice_enabled,
                       COALESCE(m.zra_vsdc_base_url, 'https://sandbox-vsdc.zra.org.zm') AS vsdc_base_url
                FROM merchant_accounts ma
                JOIN merchants m ON m.id = ma.merchant_id
                WHERE ma.id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        MerchantZraAccountSettings(
                            merchantId = rs.getString("merchant_id"),
                            accountId = rs.getString("account_id"),
                            tpin = rs.getString("zra_tpin"),
                            bhfId = rs.getString("zra_branch_id"),
                            dvcSrlNo = rs.getString("dvc_srl_no"),
                            vatRegistered = rs.getBoolean("zra_vat_registered"),
                            smartInvoiceEnabled = rs.getBoolean("smart_invoice_enabled"),
                            vsdcBaseUrl = rs.getString("vsdc_base_url"),
                        )
                    } else {
                        null
                    }
                }
            }
        }

    fun findDevice(accountId: String): StoredZraDevice? = databaseFactory.withConnection { conn ->
        conn.prepareStatement("SELECT * FROM zra_branch_devices WHERE account_id = ?").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> if (rs.next()) mapDevice(rs) else null }
        }
    }

    fun upsertDevice(device: StoredZraDevice) {
        databaseFactory.inTransaction { conn ->
            val exists = conn.prepareStatement("SELECT 1 FROM zra_branch_devices WHERE account_id = ?").use { ps ->
                ps.setString(1, device.accountId)
                ps.executeQuery().use { rs -> rs.next() }
            }
            if (!exists) {
                conn.prepareStatement(
                    """
                    INSERT INTO zra_branch_devices (
                        account_id, merchant_id, tpin, bhf_id, dvc_srl_no, vsdc_mode, vsdc_base_url,
                        sdc_id, mrc_no, cmc_key, last_invc_no, last_rcpt_no, initialized, initialized_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, device.accountId)
                    ps.setString(2, device.merchantId)
                    ps.setString(3, device.tpin)
                    ps.setString(4, device.bhfId)
                    ps.setString(5, device.dvcSrlNo)
                    ps.setString(6, device.vsdcMode.name)
                    ps.setString(7, device.vsdcBaseUrl)
                    ps.setString(8, device.sdcId)
                    ps.setString(9, device.mrcNo)
                    ps.setString(10, device.cmcKey)
                    ps.setLong(11, device.lastInvcNo)
                    ps.setLong(12, device.lastRcptNo)
                    ps.setBoolean(13, device.initialized)
                    ps.setString(14, device.initializedAt)
                    ps.setString(15, device.updatedAt)
                    ps.executeUpdate()
                }
            } else {
                conn.prepareStatement(
                    """
                    UPDATE zra_branch_devices SET
                        bhf_id = ?, dvc_srl_no = ?, vsdc_mode = ?, vsdc_base_url = ?,
                        sdc_id = ?, mrc_no = ?, cmc_key = ?, last_invc_no = ?, last_rcpt_no = ?,
                        initialized = ?, initialized_at = ?, updated_at = ?
                    WHERE account_id = ?
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, device.bhfId)
                    ps.setString(2, device.dvcSrlNo)
                    ps.setString(3, device.vsdcMode.name)
                    ps.setString(4, device.vsdcBaseUrl)
                    ps.setString(5, device.sdcId)
                    ps.setString(6, device.mrcNo)
                    ps.setString(7, device.cmcKey)
                    ps.setLong(8, device.lastInvcNo)
                    ps.setLong(9, device.lastRcptNo)
                    ps.setBoolean(10, device.initialized)
                    ps.setString(11, device.initializedAt)
                    ps.setString(12, device.updatedAt)
                    ps.setString(13, device.accountId)
                    ps.executeUpdate()
                }
            }
        }
    }

    /**
     * Atomically reserves the next sequential CIS invoice number (`last_invc_no + 1`) for this branch.
     */
    fun nextInvoiceSequence(accountId: String): Long = databaseFactory.inTransaction { conn ->
        val current = conn.prepareStatement("SELECT last_invc_no FROM zra_branch_devices WHERE account_id = ?").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong("last_invc_no") else 0L }
        }
        val next = current + 1L
        conn.prepareStatement(
            "UPDATE zra_branch_devices SET last_invc_no = ?, updated_at = ? WHERE account_id = ?",
        ).use { ps ->
            ps.setLong(1, next)
            ps.setString(2, Instant.now().toString())
            ps.setString(3, accountId)
            ps.executeUpdate()
        }
        next
    }

    fun updateLastReceiptNo(accountId: String, rcptNo: Long) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "UPDATE zra_branch_devices SET last_rcpt_no = CASE WHEN ? > last_rcpt_no THEN ? ELSE last_rcpt_no END, updated_at = ? WHERE account_id = ?",
            ).use { ps ->
                ps.setLong(1, rcptNo)
                ps.setLong(2, rcptNo)
                ps.setString(3, Instant.now().toString())
                ps.setString(4, accountId)
                ps.executeUpdate()
            }
        }
    }

    fun insertInvoice(merchantId: String, invoice: ZraFiscalInvoiceDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO zra_fiscal_invoices (
                    id, merchant_id, account_id, cis_invc_no, invoice_seq_no, org_cis_invc_no,
                    source_payment_ref, rcpt_ty_cd, tpin, bhf_id, sdc_id, mrc_no, rcpt_no, tot_rcpt_no,
                    intrl_data, rcpt_sign, vsdc_rcpt_pbct_date, qr_code_url, currency,
                    tot_taxbl_amt_minor, tot_tax_amt_minor, tot_amt_minor, vat_cat_cd, pmt_ty_cd,
                    fiscal_status, attempt_count, last_error, vsdc_request_json, vsdc_response_json,
                    created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, invoice.id)
                ps.setString(2, merchantId)
                ps.setString(3, invoice.accountId)
                ps.setString(4, invoice.cisInvcNo)
                ps.setLong(5, invoice.invoiceSeqNo)
                ps.setString(6, invoice.orgCisInvcNo)
                ps.setString(7, invoice.sourcePaymentRef)
                ps.setString(8, invoice.rcptTyCd)
                ps.setString(9, invoice.tpin)
                ps.setString(10, invoice.bhfId)
                ps.setString(11, invoice.sdcId)
                ps.setString(12, invoice.mrcNo)
                if (invoice.rcptNo != null) ps.setLong(13, invoice.rcptNo!!) else ps.setNull(13, java.sql.Types.BIGINT)
                if (invoice.totRcptNo != null) ps.setLong(14, invoice.totRcptNo!!) else ps.setNull(14, java.sql.Types.BIGINT)
                ps.setString(15, invoice.intrlData)
                ps.setString(16, invoice.rcptSign)
                ps.setString(17, invoice.vsdcRcptPbctDate)
                ps.setString(18, invoice.qrCodeUrl)
                ps.setString(19, invoice.currency)
                ps.setLong(20, Math.round(invoice.totTaxblAmt * 100.0))
                ps.setLong(21, Math.round(invoice.totTaxAmt * 100.0))
                ps.setLong(22, Math.round(invoice.totAmt * 100.0))
                ps.setString(23, invoice.vatCatCd)
                ps.setString(24, invoice.pmtTyCd)
                ps.setString(25, invoice.fiscalStatus.name)
                ps.setInt(26, invoice.attemptCount)
                ps.setString(27, invoice.lastError)
                ps.setString(28, invoice.vsdcRequestJson ?: "{}")
                ps.setString(29, invoice.vsdcResponseJson)
                ps.setString(30, invoice.createdAt)
                ps.setString(31, invoice.updatedAt)
                ps.executeUpdate()
            }
        }
    }

    fun updateInvoice(invoice: ZraFiscalInvoiceDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                UPDATE zra_fiscal_invoices SET
                    sdc_id = ?, mrc_no = ?, rcpt_no = ?, tot_rcpt_no = ?, intrl_data = ?,
                    rcpt_sign = ?, vsdc_rcpt_pbct_date = ?, qr_code_url = ?,
                    fiscal_status = ?, attempt_count = ?, last_error = ?, vsdc_response_json = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, invoice.sdcId)
                ps.setString(2, invoice.mrcNo)
                if (invoice.rcptNo != null) ps.setLong(3, invoice.rcptNo!!) else ps.setNull(3, java.sql.Types.BIGINT)
                if (invoice.totRcptNo != null) ps.setLong(4, invoice.totRcptNo!!) else ps.setNull(4, java.sql.Types.BIGINT)
                ps.setString(5, invoice.intrlData)
                ps.setString(6, invoice.rcptSign)
                ps.setString(7, invoice.vsdcRcptPbctDate)
                ps.setString(8, invoice.qrCodeUrl)
                ps.setString(9, invoice.fiscalStatus.name)
                ps.setInt(10, invoice.attemptCount)
                ps.setString(11, invoice.lastError)
                ps.setString(12, invoice.vsdcResponseJson)
                ps.setString(13, invoice.updatedAt)
                ps.setString(14, invoice.id)
                ps.executeUpdate()
            }
        }
    }

    fun findInvoiceByCisNo(accountId: String, cisInvcNo: String): ZraFiscalInvoiceDto? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM zra_fiscal_invoices WHERE account_id = ? AND cis_invc_no = ?",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, cisInvcNo)
                ps.executeQuery().use { rs -> if (rs.next()) mapInvoice(rs) else null }
            }
        }

    fun findSaleInvoiceBySourcePayment(accountId: String, sourcePaymentRef: String): ZraFiscalInvoiceDto? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM zra_fiscal_invoices WHERE account_id = ? AND source_payment_ref = ? AND rcpt_ty_cd = 'S' ORDER BY created_at DESC LIMIT 1",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, sourcePaymentRef)
                ps.executeQuery().use { rs -> if (rs.next()) mapInvoice(rs) else null }
            }
        }

    fun listInvoices(
        accountId: String,
        status: ZraFiscalStatus? = null,
        rcptTyCd: String? = null,
        limit: Int = 50,
    ): List<ZraFiscalInvoiceDto> = databaseFactory.withConnection { conn ->
        val sql = buildString {
            append("SELECT * FROM zra_fiscal_invoices WHERE account_id = ?")
            if (status != null) append(" AND fiscal_status = ?")
            if (!rcptTyCd.isNullOrBlank()) append(" AND rcpt_ty_cd = ?")
            append(" ORDER BY created_at DESC LIMIT ?")
        }
        conn.prepareStatement(sql).use { ps ->
            var idx = 1
            ps.setString(idx++, accountId)
            if (status != null) ps.setString(idx++, status.name)
            if (!rcptTyCd.isNullOrBlank()) ps.setString(idx++, rcptTyCd.uppercase())
            ps.setInt(idx, limit.coerceIn(1, 200))
            ps.executeQuery().use { rs ->
                val list = mutableListOf<ZraFiscalInvoiceDto>()
                while (rs.next()) list += mapInvoice(rs)
                list
            }
        }
    }

    private fun mapDevice(rs: ResultSet): StoredZraDevice = StoredZraDevice(
        accountId = rs.getString("account_id"),
        merchantId = rs.getString("merchant_id"),
        tpin = rs.getString("tpin"),
        bhfId = rs.getString("bhf_id"),
        dvcSrlNo = rs.getString("dvc_srl_no"),
        vsdcMode = ZraVsdcMode.valueOf(rs.getString("vsdc_mode")),
        vsdcBaseUrl = rs.getString("vsdc_base_url"),
        sdcId = rs.getString("sdc_id"),
        mrcNo = rs.getString("mrc_no"),
        cmcKey = rs.getString("cmc_key"),
        lastInvcNo = rs.getLong("last_invc_no"),
        lastRcptNo = rs.getLong("last_rcpt_no"),
        initialized = rs.getBoolean("initialized"),
        initializedAt = rs.getString("initialized_at"),
        updatedAt = rs.getString("updated_at"),
    )

    private fun mapInvoice(rs: ResultSet): ZraFiscalInvoiceDto {
        val rcptObj = rs.getObject("rcpt_no")
        val totRcptObj = rs.getObject("tot_rcpt_no")
        return ZraFiscalInvoiceDto(
            id = rs.getString("id"),
            accountId = rs.getString("account_id"),
            cisInvcNo = rs.getString("cis_invc_no"),
            invoiceSeqNo = rs.getLong("invoice_seq_no"),
            orgCisInvcNo = rs.getString("org_cis_invc_no"),
            sourcePaymentRef = rs.getString("source_payment_ref"),
            rcptTyCd = rs.getString("rcpt_ty_cd"),
            tpin = rs.getString("tpin"),
            bhfId = rs.getString("bhf_id"),
            sdcId = rs.getString("sdc_id"),
            mrcNo = rs.getString("mrc_no"),
            rcptNo = (rcptObj as? Number)?.toLong(),
            totRcptNo = (totRcptObj as? Number)?.toLong(),
            intrlData = rs.getString("intrl_data"),
            rcptSign = rs.getString("rcpt_sign"),
            vsdcRcptPbctDate = rs.getString("vsdc_rcpt_pbct_date"),
            qrCodeUrl = rs.getString("qr_code_url"),
            currency = rs.getString("currency"),
            totTaxblAmt = rs.getLong("tot_taxbl_amt_minor") / 100.0,
            totTaxAmt = rs.getLong("tot_tax_amt_minor") / 100.0,
            totAmt = rs.getLong("tot_amt_minor") / 100.0,
            vatCatCd = rs.getString("vat_cat_cd"),
            pmtTyCd = rs.getString("pmt_ty_cd"),
            fiscalStatus = ZraFiscalStatus.valueOf(rs.getString("fiscal_status")),
            attemptCount = rs.getInt("attempt_count"),
            lastError = rs.getString("last_error"),
            vsdcRequestJson = rs.getString("vsdc_request_json"),
            vsdcResponseJson = rs.getString("vsdc_response_json"),
            createdAt = rs.getString("created_at"),
            updatedAt = rs.getString("updated_at"),
        )
    }
}
