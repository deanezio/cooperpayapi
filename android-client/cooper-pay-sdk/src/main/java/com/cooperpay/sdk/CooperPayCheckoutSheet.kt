package com.cooperpay.sdk

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private enum class CheckoutRail(val label: String) {
    MOMO("MoMo ZM"),
    CARD("Card"),
    PRN("ZRA PRN"),
    NFS("NFS / Wallet"),
}

private data class ZmNetwork(val code: String, val label: String)

private fun normalizeZmMsisdn(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return when {
        digits.startsWith("260") && digits.length == 12 -> digits
        digits.startsWith("0") && digits.length == 10 -> "260${digits.drop(1)}"
        digits.length == 9 -> "260$digits"
        else -> digits
    }
}

private fun detectZmNetwork(raw: String): ZmNetwork? {
    val norm = normalizeZmMsisdn(raw)
    val prefix = if (norm.startsWith("260") && norm.length >= 5) norm.substring(3, 5) else ""
    return when (prefix) {
        "96", "76" -> ZmNetwork("mtn_momo_zm", "MTN MoMo ZM (*115#)")
        "97", "77" -> ZmNetwork("airtel_money_zm", "Airtel Money ZM (*115#)")
        "95", "75" -> ZmNetwork("zamtel_kwacha_zm", "Zamtel Kwacha (*344#)")
        else -> null
    }
}

/**
 * Drop-in Jetpack Compose Cooper Pay Checkout Sheet supporting:
 * - Zambian Mobile Money (MTN MoMo, Airtel Money, Zamtel Kwacha) with auto prefix detection
 * - Visa / Mastercard (with 3DS2 OTP verification)
 * - ZRA / Government PRN validation & auto-settlement
 * - Zambia NFS Bank Transfer & Digital Wallets
 * - Instant ZRA Smart Invoice QR Receipt rendering
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CooperPayCheckoutSheet(
    client: CooperPayClient,
    amount: Double,
    currency: String = "ZMW",
    merchantDisplayName: String = "Cooper Pay Sandbox Merchant",
    description: String = "Order #CP-2026",
    customerName: String = "Chanda Mwansa",
    customerEmail: String = "chanda@example.com",
    onResult: (CooperPayCheckoutResult) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var rail by remember { mutableStateOf(CheckoutRail.MOMO) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Mobile Money
    var momoPhone by remember { mutableStateOf("260961000001") }
    var chargeCustomer by remember { mutableStateOf(false) }
    var pendingCollectionAck by remember { mutableStateOf<CollectionAck?>(null) }

    // Card
    var cardNumber by remember { mutableStateOf("4242 4242 4242 4242") }
    var expMonth by remember { mutableStateOf("12") }
    var expYear by remember { mutableStateOf("2030") }
    var cvc by remember { mutableStateOf("424") }

    // PRN
    var prn by remember { mutableStateOf("2250000001301") }
    var prnPhone by remember { mutableStateOf("260971000001") }
    var prnLookup by remember { mutableStateOf<PrnLookupResult?>(null) }

    // NFS / Wallet
    var useWallet by remember { mutableStateOf(false) }
    var bankName by remember { mutableStateOf("Zanaco Bank Zambia") }
    var walletHandle by remember { mutableStateOf("chanda@cooperpay.co.zm") }

    // Action required (3DS2 / NFS)
    var pendingIntent by remember { mutableStateOf<PaymentIntentRecord?>(null) }
    var otpCode by remember { mutableStateOf("123456") }

    // Completed receipt
    var completedResult by remember { mutableStateOf<CooperPayCheckoutResult.Succeeded?>(null) }

    fun reset() {
        errorMsg = null
        pendingCollectionAck = null
        pendingIntent = null
        completedResult = null
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, CooperBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column {
            // Cooper Signature Orange Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(CooperOrange, Color(0xFFFF7C36), Color(0xFFFF964F)),
                        ),
                    )
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cooper Pay",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                    Text(
                        text = "SANDBOX",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CooperOrange,
                        modifier = Modifier
                            .background(Color.White, RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$merchantDisplayName • $description",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.92f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$currency ${"%.2f".format(amount)}",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                )
            }

            Column(modifier = Modifier.padding(18.dp)) {
                errorMsg?.let { err ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CooperErrorSoft),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    ) {
                        Text(
                            text = err,
                            color = CooperError,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                // 1. COMPLETED RECEIPT + ZRA SMART INVOICE QR
                completedResult?.let { done ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CooperGreenSoft),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = CooperGreen)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Payment Completed", fontWeight = FontWeight.Bold, color = CooperGreen)
                                Text(
                                    "${done.amountDisplay} via ${done.methodLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CooperGreen,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    ReceiptKvRow("Reference", done.reference)
                    Spacer(Modifier.height(12.dp))
                    done.zraReceipt?.let { ZraSmartInvoiceReceiptCard(it) }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { reset() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = CooperOrange),
                    ) {
                        Text("Make Another Payment")
                    }
                    return@Column
                }

                // 2. PENDING 2-STEP MOMO CONFIRMATION
                pendingCollectionAck?.let { ack ->
                    Text(
                        text = "Confirm Mobile Money Charge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = CooperOrangeDeep,
                    )
                    Spacer(Modifier.height(8.dp))
                    ReceiptKvRow("Internal Ref", ack.internalReference)
                    ReceiptKvRow("Request Amount", "ZMW ${"%.2f".format(ack.requestAmount)}")
                    ReceiptKvRow("Transaction Fee", "ZMW ${"%.2f".format(ack.transactionCharge)}")
                    ReceiptKvRow("Total Payable", "ZMW ${"%.2f".format(ack.transactionAmount)}")
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                errorMsg = null
                                runCatching {
                                    client.confirmCollection(ack.internalReference)
                                    client.getCollection(ack.internalReference)
                                }.onSuccess { col ->
                                    pendingCollectionAck = null
                                    if (col.transactionStatus == "COMPLETED") {
                                        val res = CooperPayCheckoutResult.Succeeded(
                                            reference = col.internalReference,
                                            amountDisplay = "${col.transactionCurrency} ${"%.2f".format(col.transactionAmount)}",
                                            methodLabel = col.institutionName,
                                            zraReceipt = col.zraFiscalReceipt,
                                        )
                                        completedResult = res
                                        onResult(res)
                                    } else {
                                        errorMsg = "${col.transactionStatus}: ${col.statusMessage}"
                                        onResult(CooperPayCheckoutResult.Failed(errorMsg!!))
                                    }
                                }.onFailure { errorMsg = it.message }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.height(18.dp))
                        else Text("Send Mobile Money PIN Prompt")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { reset() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                    return@Column
                }

                // 3. PENDING 3DS2 OTP OR BANK TRANSFER ACTION
                pendingIntent?.nextAction?.let { action ->
                    Text(
                        text = action.title.ifBlank { "Complete Verification" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = CooperOrangeDeep,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(action.instructions, style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                    action.bankAccountNumber?.let { accNo ->
                        Spacer(Modifier.height(8.dp))
                        ReceiptKvRow("Account Name", action.bankAccountName ?: "")
                        ReceiptKvRow("Account #", accNo)
                        ReceiptKvRow("Reference", action.bankReference ?: "")
                    }
                    if (action.type == "THREE_DS_CHALLENGE" || action.type == "MOBILE_MONEY_PROMPT") {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { otpCode = it },
                            label = { Text("OTP / PIN Code") },
                            supportingText = action.sandboxHint?.let { h -> { Text(h) } },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val pi = pendingIntent ?: return@Button
                            scope.launch {
                                busy = true
                                errorMsg = null
                                runCatching {
                                    client.completePaymentAction(
                                        intentId = pi.id,
                                        clientSecret = pi.clientSecret,
                                        challengeId = action.challengeId,
                                        otpOrPin = otpCode.trim(),
                                    )
                                }.onSuccess { updated ->
                                    pendingIntent = null
                                    if (updated.status == "SUCCEEDED" || updated.status == "REQUIRES_CAPTURE") {
                                        val res = CooperPayCheckoutResult.Succeeded(
                                            reference = updated.id,
                                            amountDisplay = "${updated.currency} ${"%.2f".format(updated.amountMinor / 100.0)}",
                                            methodLabel = updated.paymentMethod?.displayLabel ?: "Cooper Pay",
                                            zraReceipt = updated.zraFiscalReceipt,
                                        )
                                        completedResult = res
                                        onResult(res)
                                    } else {
                                        errorMsg = updated.failureMessage ?: "Payment ${updated.status}"
                                        onResult(CooperPayCheckoutResult.Failed(errorMsg!!))
                                    }
                                }.onFailure { errorMsg = it.message }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy) "Verifying..." else "Verify & Complete")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { reset() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                    return@Column
                }

                // 4. PAYMENT METHOD SELECTOR
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CheckoutRail.entries.forEach { item ->
                        val icon = when (item) {
                            CheckoutRail.MOMO -> Icons.Default.PhoneAndroid
                            CheckoutRail.CARD -> Icons.Default.CreditCard
                            CheckoutRail.PRN -> Icons.AutoMirrored.Filled.ReceiptLong
                            CheckoutRail.NFS -> Icons.Default.AccountBalance
                        }
                        FilterChip(
                            selected = rail == item,
                            onClick = { rail = item; errorMsg = null },
                            label = { Text(item.label) },
                            leadingIcon = { Icon(icon, contentDescription = null) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CooperOrangeSoft,
                                selectedLabelColor = CooperOrangeDeep,
                                selectedLeadingIconColor = CooperOrange,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                when (rail) {
                    CheckoutRail.MOMO -> {
                        val detected = detectZmNetwork(momoPhone)
                        OutlinedTextField(
                            value = momoPhone,
                            onValueChange = { momoPhone = it },
                            label = { Text("Zambian Mobile Money Number (+260)") },
                            supportingText = {
                                Text(
                                    text = detected?.label ?: "Enter 096/076 (MTN), 097/077 (Airtel), or 095/075 (Zamtel)",
                                    color = if (detected != null) CooperOrangeDeep else CooperMuted,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssistChip(onClick = { momoPhone = "260961000001" }, label = { Text("MTN Approve") })
                            AssistChip(onClick = { momoPhone = "260971000001" }, label = { Text("Airtel Approve") })
                            AssistChip(onClick = { momoPhone = "260951000001" }, label = { Text("Zamtel Approve") })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Pass fee to customer", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = chargeCustomer, onCheckedChange = { chargeCustomer = it })
                        }
                        Button(
                            onClick = {
                                val net = detectZmNetwork(momoPhone)
                                if (currency != "ZMW") {
                                    errorMsg = "Zambian Mobile Money collections require ZMW."
                                    return@Button
                                }
                                if (net == null) {
                                    errorMsg = "Enter a valid Zambian mobile money number."
                                    return@Button
                                }
                                scope.launch {
                                    busy = true
                                    errorMsg = null
                                    runCatching {
                                        client.initializeMobileMoney(
                                            amount = amount,
                                            providerCode = net.code,
                                            msisdn = normalizeZmMsisdn(momoPhone),
                                            customerName = customerName,
                                            customerEmail = customerEmail,
                                            description = description,
                                            chargeCustomer = chargeCustomer,
                                        )
                                    }.onSuccess { pendingCollectionAck = it }
                                        .onFailure { errorMsg = it.message }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (busy) "Calculating Fee..." else "Pay $currency ${"%.2f".format(amount)} with Mobile Money")
                        }
                    }

                    CheckoutRail.CARD -> {
                        OutlinedTextField(
                            value = cardNumber,
                            onValueChange = { cardNumber = it },
                            label = { Text("Card Number") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = expMonth, onValueChange = { expMonth = it }, label = { Text("MM") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = expYear, onValueChange = { expYear = it }, label = { Text("YYYY") }, modifier = Modifier.weight(1.2f))
                            OutlinedTextField(value = cvc, onValueChange = { cvc = it }, label = { Text("CVC") }, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssistChip(onClick = { cardNumber = "4242 4242 4242 4242"; cvc = "424" }, label = { Text("Visa Instant") })
                            AssistChip(onClick = { cardNumber = "4000 0025 0000 3155"; cvc = "315" }, label = { Text("3DS2 OTP") })
                            AssistChip(onClick = { cardNumber = "4000 0000 0000 0002"; cvc = "002" }, label = { Text("Declined") })
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    busy = true
                                    errorMsg = null
                                    runCatching {
                                        val pi = client.createPaymentIntent(
                                            amountMinor = (amount * 100).toLong(),
                                            currency = currency,
                                            description = description,
                                            customerName = customerName,
                                            customerEmail = customerEmail,
                                        )
                                        client.confirmPaymentIntent(
                                            intentId = pi.id,
                                            clientSecret = pi.clientSecret,
                                            paymentMethodJson = buildJsonObject {
                                                put("type", "CARD")
                                                put("card", buildJsonObject {
                                                    put("cardNumber", cardNumber.replace(" ", ""))
                                                    put("expiryMonth", expMonth.toIntOrNull() ?: 12)
                                                    put("expiryYear", expYear.toIntOrNull() ?: 2030)
                                                    put("cvc", cvc)
                                                    put("cardholderName", customerName)
                                                })
                                            },
                                        )
                                    }.onSuccess { confirmed ->
                                        if (confirmed.status == "REQUIRES_ACTION" && confirmed.nextAction != null) {
                                            otpCode = "123456"
                                            pendingIntent = confirmed
                                        } else if (confirmed.status == "SUCCEEDED" || confirmed.status == "REQUIRES_CAPTURE") {
                                            val res = CooperPayCheckoutResult.Succeeded(
                                                reference = confirmed.id,
                                                amountDisplay = "${confirmed.currency} ${"%.2f".format(confirmed.amountMinor / 100.0)}",
                                                methodLabel = confirmed.paymentMethod?.displayLabel ?: "Card",
                                                zraReceipt = confirmed.zraFiscalReceipt,
                                            )
                                            completedResult = res
                                            onResult(res)
                                        } else {
                                            errorMsg = confirmed.failureMessage ?: "Card payment ${confirmed.status}"
                                            onResult(CooperPayCheckoutResult.Failed(errorMsg!!))
                                        }
                                    }.onFailure { errorMsg = it.message }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (busy) "Processing Card..." else "Pay $currency ${"%.2f".format(amount)} by Card")
                        }
                    }

                    CheckoutRail.PRN -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = prn,
                                onValueChange = { prn = it },
                                label = { Text("ZRA / MDA PRN") },
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        errorMsg = null
                                        runCatching { client.lookupPrn(prn) }
                                            .onSuccess { prnLookup = it }
                                            .onFailure { errorMsg = it.message }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                            ) { Text("Verify") }
                        }
                        prnLookup?.let { info ->
                            Spacer(Modifier.height(8.dp))
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (info.eligible) CooperGreenSoft else CooperErrorSoft,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "${info.prn}: ${info.status} — ${info.message}",
                                    color = if (info.eligible) CooperGreen else CooperError,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = prnPhone,
                            onValueChange = { prnPhone = it },
                            label = { Text("Payer Mobile Money Number") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val net = detectZmNetwork(prnPhone) ?: run {
                                    errorMsg = "Enter a valid Zambian mobile money number."
                                    return@Button
                                }
                                scope.launch {
                                    busy = true
                                    errorMsg = null
                                    runCatching {
                                        val ack = client.collectForPaymentPrn(
                                            prn = prn.trim(),
                                            amount = amount,
                                            providerCode = net.code,
                                            msisdn = normalizeZmMsisdn(prnPhone),
                                            customerName = customerName,
                                        )
                                        client.getCollection(ack.internalReference)
                                    }.onSuccess { col ->
                                        if (col.transactionStatus == "COMPLETED") {
                                            val res = CooperPayCheckoutResult.Succeeded(
                                                reference = "${col.internalReference} (PRN ${col.prn})",
                                                amountDisplay = "${col.transactionCurrency} ${"%.2f".format(col.transactionAmount)}",
                                                methodLabel = col.institutionName,
                                                zraReceipt = col.zraFiscalReceipt,
                                            )
                                            completedResult = res
                                            onResult(res)
                                        } else {
                                            errorMsg = "${col.transactionStatus}: ${col.statusMessage}"
                                        }
                                    }.onFailure { errorMsg = it.message }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (busy) "Settling PRN..." else "Validate & Settle ZRA PRN")
                        }
                    }

                    CheckoutRail.NFS -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !useWallet, onClick = { useWallet = false }, label = { Text("Zambia NFS Bank") })
                            FilterChip(selected = useWallet, onClick = { useWallet = true }, label = { Text("Cooper Wallet") })
                        }
                        Spacer(Modifier.height(8.dp))
                        if (!useWallet) {
                            OutlinedTextField(
                                value = bankName,
                                onValueChange = { bankName = it },
                                label = { Text("Zambian Bank") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            OutlinedTextField(
                                value = walletHandle,
                                onValueChange = { walletHandle = it },
                                label = { Text("Cooper Wallet Handle") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    busy = true
                                    errorMsg = null
                                    runCatching {
                                        val pi = client.createPaymentIntent(
                                            amountMinor = (amount * 100).toLong(),
                                            currency = currency,
                                            description = description,
                                            customerName = customerName,
                                            customerEmail = customerEmail,
                                        )
                                        val pmJson = if (!useWallet) {
                                            buildJsonObject {
                                                put("type", "BANK_TRANSFER")
                                                put("bankTransfer", buildJsonObject {
                                                    put("rail", "ZAMBIA_NFS_INSTANT")
                                                    put("bankName", bankName)
                                                    put("accountHolderName", customerName)
                                                })
                                            }
                                        } else {
                                            buildJsonObject {
                                                put("type", "DIGITAL_WALLET")
                                                put("wallet", buildJsonObject {
                                                    put("provider", "COOPER_WALLET")
                                                    put("walletHandle", walletHandle)
                                                })
                                            }
                                        }
                                        client.confirmPaymentIntent(pi.id, pi.clientSecret, pmJson)
                                    }.onSuccess { confirmed ->
                                        if (confirmed.status == "REQUIRES_ACTION" && confirmed.nextAction != null) {
                                            pendingIntent = confirmed
                                        } else if (confirmed.status == "SUCCEEDED") {
                                            val res = CooperPayCheckoutResult.Succeeded(
                                                reference = confirmed.id,
                                                amountDisplay = "${confirmed.currency} ${"%.2f".format(confirmed.amountMinor / 100.0)}",
                                                methodLabel = confirmed.paymentMethod?.displayLabel ?: "Cooper Pay",
                                                zraReceipt = confirmed.zraFiscalReceipt,
                                            )
                                            completedResult = res
                                            onResult(res)
                                        } else {
                                            errorMsg = confirmed.failureMessage ?: "Payment ${confirmed.status}"
                                        }
                                    }.onFailure { errorMsg = it.message }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (busy) "Starting..." else "Continue Payment")
                        }
                    }
                }
            }
        }
    }
}
