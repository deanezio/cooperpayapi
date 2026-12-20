package com.cooperpay.gateway.wallets

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.MerchantWalletDto
import com.cooperpay.shared.MerchantWalletType
import com.cooperpay.shared.WalletTransferResponse
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

class WalletRepository(private val databaseFactory: DatabaseFactory) {

    fun ensureWalletsExist(
        merchantId: String,
        accountId: String,
        currencies: List<String>,
    ) {
        val normalized = currencies.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
        if (normalized.isEmpty()) return
        val now = Instant.now().toString()
        databaseFactory.inTransaction { conn ->
            for (currency in normalized) {
                for (walletType in MerchantWalletType.entries) {
                    ensureSingleWallet(conn, merchantId, accountId, currency, walletType, now)
                }
            }
        }
    }

    fun findWallets(
        accountId: String,
        currency: String? = null,
        walletType: MerchantWalletType? = null,
    ): List<MerchantWalletDto> = databaseFactory.withConnection { conn ->
        val sql = buildString {
            append("SELECT * FROM merchant_wallets WHERE account_id = ?")
            if (currency != null) append(" AND currency = ?")
            if (walletType != null) append(" AND wallet_type = ?")
            append(" ORDER BY currency ASC, CASE wallet_type WHEN 'MERCHANT_COLLECTION' THEN 1 WHEN 'MERCHANT_PAYOUT' THEN 2 ELSE 3 END")
        }
        conn.prepareStatement(sql).use { ps ->
            var idx = 1
            ps.setString(idx++, accountId)
            if (currency != null) ps.setString(idx++, currency.uppercase())
            if (walletType != null) ps.setString(idx, walletType.name)
            ps.executeQuery().use { rs ->
                val wallets = mutableListOf<MerchantWalletDto>()
                while (rs.next()) {
                    wallets += mapWallet(rs)
                }
                wallets
            }
        }
    }

    /**
     * Records an authorization hold (manual capture) as `uncleared_balance` in MERCHANT_COLLECTION.
     */
    fun recordAuthorizationHold(
        merchantId: String,
        accountId: String,
        currency: String,
        amountMinor: Long,
    ) {
        if (amountMinor <= 0L) return
        val curr = currency.trim().uppercase()
        val now = Instant.now().toString()
        databaseFactory.inTransaction { conn ->
            ensureSingleWallet(conn, merchantId, accountId, curr, MerchantWalletType.MERCHANT_COLLECTION, now)
            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET uncleared_balance_minor = uncleared_balance_minor + ?, updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, amountMinor)
                ps.setString(2, now)
                ps.setString(3, accountId)
                ps.setString(4, curr)
                ps.setString(5, MerchantWalletType.MERCHANT_COLLECTION.name)
                ps.executeUpdate()
            }
        }
    }

    /**
     * Releases an uncleared authorization hold when a manual-capture intent is voided/canceled.
     */
    fun releaseAuthorizationHold(
        accountId: String,
        currency: String,
        amountMinor: Long,
    ) {
        if (amountMinor <= 0L) return
        val curr = currency.trim().uppercase()
        val now = Instant.now().toString()
        databaseFactory.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET uncleared_balance_minor = CASE
                    WHEN uncleared_balance_minor >= ? THEN uncleared_balance_minor - ?
                    ELSE 0
                END,
                updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, amountMinor)
                ps.setLong(2, amountMinor)
                ps.setString(3, now)
                ps.setString(4, accountId)
                ps.setString(5, curr)
                ps.setString(6, MerchantWalletType.MERCHANT_COLLECTION.name)
                ps.executeUpdate()
            }
        }
    }

    /**
     * Credits a captured collection into MERCHANT_COLLECTION.
     * For card payments where a rolling reserve applies, 10% is allocated to `reserve_balance`
     * and 90% to `available_balance`. Releases any prior `uncleared_balance` hold if capturing an auth hold.
     */
    fun recordCapturedCollection(
        merchantId: String,
        accountId: String,
        currency: String,
        capturedAmountMinor: Long,
        applyCardRollingReserve: Boolean,
        releaseUnclearedMinor: Long = 0L,
    ) {
        if (capturedAmountMinor <= 0L) return
        val curr = currency.trim().uppercase()
        val now = Instant.now().toString()
        val reserveMinor = if (applyCardRollingReserve) (capturedAmountMinor * 10L) / 100L else 0L
        val availableMinor = capturedAmountMinor - reserveMinor

        databaseFactory.inTransaction { conn ->
            ensureSingleWallet(conn, merchantId, accountId, curr, MerchantWalletType.MERCHANT_COLLECTION, now)
            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET available_balance_minor = available_balance_minor + ?,
                    reserve_balance_minor = reserve_balance_minor + ?,
                    uncleared_balance_minor = CASE
                        WHEN uncleared_balance_minor >= ? THEN uncleared_balance_minor - ?
                        ELSE 0
                    END,
                    updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, availableMinor)
                ps.setLong(2, reserveMinor)
                ps.setLong(3, releaseUnclearedMinor)
                ps.setLong(4, releaseUnclearedMinor)
                ps.setString(5, now)
                ps.setString(6, accountId)
                ps.setString(7, curr)
                ps.setString(8, MerchantWalletType.MERCHANT_COLLECTION.name)
                ps.executeUpdate()
            }
        }
    }

    /**
     * Debits MERCHANT_COLLECTION when a merchant issues a full or partial refund.
     */
    fun recordRefundDebit(
        merchantId: String,
        accountId: String,
        currency: String,
        refundAmountMinor: Long,
    ) {
        if (refundAmountMinor <= 0L) return
        val curr = currency.trim().uppercase()
        val now = Instant.now().toString()
        databaseFactory.inTransaction { conn ->
            ensureSingleWallet(conn, merchantId, accountId, curr, MerchantWalletType.MERCHANT_COLLECTION, now)
            val current = findSingleWalletRaw(conn, accountId, curr, MerchantWalletType.MERCHANT_COLLECTION) ?: return@inTransaction
            val fromAvailable = minOf(current.availableMinor, refundAmountMinor)
            val remaining = refundAmountMinor - fromAvailable
            val fromReserve = minOf(current.reserveMinor, remaining)

            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET available_balance_minor = ?,
                    reserve_balance_minor = ?,
                    updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, (current.availableMinor - fromAvailable).coerceAtLeast(0L))
                ps.setLong(2, (current.reserveMinor - fromReserve).coerceAtLeast(0L))
                ps.setString(3, now)
                ps.setString(4, accountId)
                ps.setString(5, curr)
                ps.setString(6, MerchantWalletType.MERCHANT_COLLECTION.name)
                ps.executeUpdate()
            }
        }
    }

    /**
     * Atomically transfers available funds between wallets of the same currency
     * (e.g. provisioning MERCHANT_PAYOUT or SERVICE_PAYMENTS from MERCHANT_COLLECTION).
     */
    fun transferBetweenWallets(
        merchantId: String,
        accountId: String,
        currency: String,
        sourceType: MerchantWalletType,
        destinationType: MerchantWalletType,
        amountMinor: Long,
        reference: String?,
    ): WalletTransferResponse {
        val curr = currency.trim().uppercase()
        val now = Instant.now().toString()
        val transferId = "wtr_${UUID.randomUUID().toString().replace("-", "").take(18)}"

        return databaseFactory.inTransaction { conn ->
            ensureSingleWallet(conn, merchantId, accountId, curr, sourceType, now)
            ensureSingleWallet(conn, merchantId, accountId, curr, destinationType, now)

            val source = findSingleWalletRaw(conn, accountId, curr, sourceType)
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                    message = "Source wallet ($sourceType, $curr) was not found.",
                )
            if (source.availableMinor < amountMinor) {
                throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.INSUFFICIENT_WALLET_BALANCE,
                    message = "Insufficient available_balance in ${sourceType.name} ($curr). Available: ${minorToMajor(source.availableMinor)}, requested: ${minorToMajor(amountMinor)}.",
                )
            }

            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET available_balance_minor = available_balance_minor - ?, updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, amountMinor)
                ps.setString(2, now)
                ps.setString(3, accountId)
                ps.setString(4, curr)
                ps.setString(5, sourceType.name)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                UPDATE merchant_wallets
                SET available_balance_minor = available_balance_minor + ?, updated_at = ?
                WHERE account_id = ? AND currency = ? AND wallet_type = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setLong(1, amountMinor)
                ps.setString(2, now)
                ps.setString(3, accountId)
                ps.setString(4, curr)
                ps.setString(5, destinationType.name)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO wallet_transfers (
                    id, merchant_id, account_id, currency, source_wallet_type,
                    destination_wallet_type, amount_minor, reference, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, transferId)
                ps.setString(2, merchantId)
                ps.setString(3, accountId)
                ps.setString(4, curr)
                ps.setString(5, sourceType.name)
                ps.setString(6, destinationType.name)
                ps.setLong(7, amountMinor)
                ps.setString(8, reference?.trim()?.takeIf { it.isNotEmpty() })
                ps.setString(9, now)
                ps.executeUpdate()
            }

            val updatedSource = findSingleWalletDto(conn, accountId, curr, sourceType)!!
            val updatedDest = findSingleWalletDto(conn, accountId, curr, destinationType)!!

            WalletTransferResponse(
                transferId = transferId,
                currency = curr,
                sourceWalletType = sourceType,
                destinationWalletType = destinationType,
                amount = minorToMajor(amountMinor),
                amountMinor = amountMinor,
                reference = reference?.trim()?.takeIf { it.isNotEmpty() },
                sourceWallet = updatedSource,
                destinationWallet = updatedDest,
                createdAt = now,
            )
        }
    }

    private fun ensureSingleWallet(
        conn: Connection,
        merchantId: String,
        accountId: String,
        currency: String,
        walletType: MerchantWalletType,
        now: String,
    ) {
        val exists = conn.prepareStatement(
            "SELECT 1 FROM merchant_wallets WHERE account_id = ? AND currency = ? AND wallet_type = ?",
        ).use { ps ->
            ps.setString(1, accountId)
            ps.setString(2, currency)
            ps.setString(3, walletType.name)
            ps.executeQuery().use { rs -> rs.next() }
        }
        if (exists) return

        conn.prepareStatement(
            """
            INSERT INTO merchant_wallets (
                id, merchant_id, account_id, currency, wallet_type,
                available_balance_minor, uncleared_balance_minor, reserve_balance_minor, updated_at
            ) VALUES (?, ?, ?, ?, ?, 0, 0, 0, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, "wal_${UUID.randomUUID().toString().replace("-", "").take(18)}")
            ps.setString(2, merchantId)
            ps.setString(3, accountId)
            ps.setString(4, currency)
            ps.setString(5, walletType.name)
            ps.setString(6, now)
            ps.executeUpdate()
        }
    }

    private data class RawWalletBalances(
        val availableMinor: Long,
        val unclearedMinor: Long,
        val reserveMinor: Long,
    )

    private fun findSingleWalletRaw(
        conn: Connection,
        accountId: String,
        currency: String,
        walletType: MerchantWalletType,
    ): RawWalletBalances? = conn.prepareStatement(
        """
        SELECT available_balance_minor, uncleared_balance_minor, reserve_balance_minor
        FROM merchant_wallets
        WHERE account_id = ? AND currency = ? AND wallet_type = ?
        """.trimIndent(),
    ).use { ps ->
        ps.setString(1, accountId)
        ps.setString(2, currency)
        ps.setString(3, walletType.name)
        ps.executeQuery().use { rs ->
            if (rs.next()) {
                RawWalletBalances(
                    availableMinor = rs.getLong("available_balance_minor"),
                    unclearedMinor = rs.getLong("uncleared_balance_minor"),
                    reserveMinor = rs.getLong("reserve_balance_minor"),
                )
            } else {
                null
            }
        }
    }

    private fun findSingleWalletDto(
        conn: Connection,
        accountId: String,
        currency: String,
        walletType: MerchantWalletType,
    ): MerchantWalletDto? = conn.prepareStatement(
        "SELECT * FROM merchant_wallets WHERE account_id = ? AND currency = ? AND wallet_type = ?",
    ).use { ps ->
        ps.setString(1, accountId)
        ps.setString(2, currency)
        ps.setString(3, walletType.name)
        ps.executeQuery().use { rs -> if (rs.next()) mapWallet(rs) else null }
    }

    private fun mapWallet(rs: ResultSet): MerchantWalletDto {
        val availableMinor = rs.getLong("available_balance_minor")
        val unclearedMinor = rs.getLong("uncleared_balance_minor")
        val reserveMinor = rs.getLong("reserve_balance_minor")
        val actualMinor = availableMinor + unclearedMinor + reserveMinor
        return MerchantWalletDto(
            availableBalance = minorToMajor(availableMinor),
            actualBalance = minorToMajor(actualMinor),
            currency = rs.getString("currency"),
            unclearedBalance = minorToMajor(unclearedMinor),
            reserveBalance = minorToMajor(reserveMinor),
            walletType = MerchantWalletType.valueOf(rs.getString("wallet_type")),
        )
    }

    private fun minorToMajor(minor: Long): Double = minor / 100.0
}
