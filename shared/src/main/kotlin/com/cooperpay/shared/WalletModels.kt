package com.cooperpay.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Cooper Pay merchant wallet categories per currency.
 */
@Serializable
enum class MerchantWalletType(val description: String) {
    /**
     * Holds funds accumulated from customer payment collections for a specific currency.
     * Direct deposits into the merchant account also reside in this wallet.
     */
    MERCHANT_COLLECTION(
        "Holds funds accumulated from collections and direct deposits for a specific currency.",
    ),

    /**
     * Special wallet holding funds designated by the merchant for disbursements/payouts.
     * Funded by transferring from MERCHANT_COLLECTION.
     */
    MERCHANT_PAYOUT(
        "Holds funds designated for disbursements/payouts, provisioned by transferring from MERCHANT_COLLECTION.",
    ),

    /**
     * Special wallet holding funds designated for service payments (e.g., ZRA PRN / tax & bill payments).
     * Funded by transferring from MERCHANT_COLLECTION.
     */
    SERVICE_PAYMENTS(
        "Holds funds designated for service payments (e.g., ZRA PRN & utility payments), provisioned from MERCHANT_COLLECTION.",
    ),
}

/**
 * Single currency wallet balance breakdown returned by Cooper Pay Balance Inquiry
 * (`GET /data/wallet-balances` and `GET /api/data/wallet-balances`).
 *
 * Invariant: `actual_balance = available_balance + uncleared_balance + reserve_balance`.
 */
@Serializable
data class MerchantWalletDto(
    @SerialName("available_balance")
    val availableBalance: Double,
    @SerialName("actual_balance")
    val actualBalance: Double,
    @SerialName("currency")
    val currency: String,
    @SerialName("uncleared_balance")
    val unclearedBalance: Double,
    @SerialName("reserve_balance")
    val reserveBalance: Double,
    @SerialName("wallet_type")
    val walletType: MerchantWalletType,
)

@Serializable
data class WalletBalancesResponse(
    @SerialName("merchant_wallets")
    val merchantWallets: List<MerchantWalletDto>,
)

/**
 * Allows a merchant to provision funds into MERCHANT_PAYOUT or SERVICE_PAYMENTS
 * by transferring available funds from MERCHANT_COLLECTION (or back to MERCHANT_COLLECTION).
 */
@Serializable
data class WalletTransferRequest(
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    @SerialName("source_wallet_type")
    val sourceWalletType: MerchantWalletType = MerchantWalletType.MERCHANT_COLLECTION,
    @SerialName("destination_wallet_type")
    val destinationWalletType: MerchantWalletType,
    @SerialName("amount_minor")
    val amountMinor: Long,
    val reference: String? = null,
)

@Serializable
data class WalletTransferResponse(
    val transferId: String,
    val currency: String,
    @SerialName("source_wallet_type")
    val sourceWalletType: MerchantWalletType,
    @SerialName("destination_wallet_type")
    val destinationWalletType: MerchantWalletType,
    val amount: Double,
    @SerialName("amount_minor")
    val amountMinor: Long,
    val reference: String? = null,
    @SerialName("source_wallet")
    val sourceWallet: MerchantWalletDto,
    @SerialName("destination_wallet")
    val destinationWallet: MerchantWalletDto,
    val createdAt: String,
)
