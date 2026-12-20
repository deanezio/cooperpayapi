package com.cooperpay.client

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooperpay.sdk.CollectionRecord
import com.cooperpay.sdk.CooperBorder
import com.cooperpay.sdk.CooperError
import com.cooperpay.sdk.CooperErrorSoft
import com.cooperpay.sdk.CooperGreen
import com.cooperpay.sdk.CooperGreenSoft
import com.cooperpay.sdk.CooperMuted
import com.cooperpay.sdk.CooperOrangeDeep
import com.cooperpay.sdk.CooperPayClient
import com.cooperpay.sdk.PaymentIntentRecord
import com.cooperpay.sdk.ZraDeviceStatus
import com.cooperpay.sdk.ZraFiscalReceipt
import com.cooperpay.sdk.ZraInvoiceRecord
import com.cooperpay.sdk.ZraSmartInvoiceReceiptCard
import kotlinx.coroutines.launch

@Composable
fun ActivityAndZraScreen(client: CooperPayClient) {
    val scope = rememberCoroutineScope()
    var showZra by remember { mutableStateOf(false) }
    var intents by remember { mutableStateOf<List<PaymentIntentRecord>>(emptyList()) }
    var collections by remember { mutableStateOf<List<CollectionRecord>>(emptyList()) }
    var zraDevice by remember { mutableStateOf<ZraDeviceStatus?>(null) }
    var zraInvoices by remember { mutableStateOf<List<ZraInvoiceRecord>>(emptyList()) }
    var qrReceiptDialog by remember { mutableStateOf<ZraFiscalReceipt?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            error = null
            runCatching {
                intents = client.listTransactions().intents
                collections = client.listCollections()
                zraDevice = client.getZraDevice()
                zraInvoices = client.listZraInvoices()
            }.onFailure { error = it.message }
        }
    }

    LaunchedEffect(client) { refresh() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ledger & ZRA Smart Invoice", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showZra, onClick = { showZra = false }, label = { Text("Transactions & Refunds") })
                FilterChip(selected = showZra, onClick = { showZra = true }, label = { Text("ZRA Smart Invoice") })
            }
        }

        error?.let { err ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CooperErrorSoft), modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = CooperError, modifier = Modifier.padding(12.dp))
                }
            }
        }
        notice?.let { ok ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CooperGreenSoft), modifier = Modifier.fillMaxWidth()) {
                    Text(ok, color = CooperGreen, modifier = Modifier.padding(12.dp))
                }
            }
        }

        if (!showZra) {
            items(intents, key = { it.id }) { pi ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CooperBorder),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${pi.currency} ${"%.2f".format(pi.amountMinor / 100.0)}",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(pi.status, color = CooperOrangeDeep, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        }
                        Text("${pi.id} • ${pi.paymentMethod?.displayLabel ?: "Unassigned"}", style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (pi.status == "REQUIRES_CAPTURE") {
                                Button(onClick = {
                                    scope.launch {
                                        runCatching { client.capturePaymentIntent(pi.id) }
                                            .onSuccess { notice = "Captured ${pi.id}"; refresh() }
                                            .onFailure { error = it.message }
                                    }
                                }) { Text("Capture") }
                            }
                            if (pi.status == "SUCCEEDED" && pi.amountCapturedMinor - pi.amountRefundedMinor > 0) {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        runCatching { client.createRefund(pi.id, "Refund from Android app") }
                                            .onSuccess { notice = "Refund issued for ${pi.id}"; refresh() }
                                            .onFailure { error = it.message }
                                    }
                                }) { Text("Refund") }
                            }
                            pi.zraFiscalReceipt?.let { rec ->
                                OutlinedButton(onClick = { qrReceiptDialog = rec }) { Text("ZRA QR") }
                            }
                        }
                    }
                }
            }

            items(collections, key = { it.internalReference }) { col ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CooperBorder),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${col.transactionCurrency} ${"%.2f".format(col.transactionAmount)}", fontWeight = FontWeight.Bold)
                            Text(col.transactionStatus, color = CooperOrangeDeep, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        }
                        Text("${col.institutionName} • ${col.internalReference}", style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                        col.prn?.let { Text("PRN: $it (${col.prnStatus ?: "SETTLED"})", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                        col.zraFiscalReceipt?.let { rec ->
                            OutlinedButton(onClick = { qrReceiptDialog = rec }) { Text("View ZRA QR Receipt") }
                        }
                    }
                }
            }
        } else {
            zraDevice?.let { dev ->
                item {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CooperBorder),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("VSDC Branch Device", fontWeight = FontWeight.Bold)
                            Text("TPIN: ${dev.tpin} • Branch: ${dev.bhfId} • Mode: ${dev.vsdcMode}", style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                            Text("SDC: ${dev.sdcId ?: "—"} • Inv #${dev.lastInvcNo} / Rcpt #${dev.lastRcptNo}", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching { client.retryPendingZra() }
                                        .onSuccess { notice = it; refresh() }
                                        .onFailure { error = it.message }
                                }
                            }) { Text("Retry Pending Offline Queue") }
                        }
                    }
                }
            }

            items(zraInvoices, key = { it.id }) { inv ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CooperBorder),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(inv.cisInvcNo, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            Text(
                                "${if (inv.rcptTyCd == "R") "CREDIT NOTE" else "SALES"} • ${inv.currency} ${"%.2f".format(inv.totAmt)} (VAT ${"%.2f".format(inv.totTaxAmt)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = CooperMuted,
                            )
                            Text(inv.fiscalStatus, style = MaterialTheme.typography.labelSmall, color = CooperGreen, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = {
                            qrReceiptDialog = ZraFiscalReceipt(
                                receiptNumber = inv.rcptNo?.let { "ZRA-SI-$it" } ?: inv.cisInvcNo,
                                fiscalCode = inv.rcptSign ?: "PENDING",
                                tpin = inv.tpin,
                                branchId = inv.bhfId,
                                qrVerificationUrl = inv.qrCodeUrl ?: "https://sandbox-vsdc.zra.org.zm/verify/${inv.cisInvcNo}",
                                issuedAt = inv.updatedAt,
                                sdcId = inv.sdcId,
                                totTaxAmt = inv.totTaxAmt,
                                totAmt = inv.totAmt,
                                vatCatCd = inv.vatCatCd,
                                fiscalStatus = inv.fiscalStatus,
                            )
                        }) { Text("QR") }
                    }
                }
            }
        }
    }

    qrReceiptDialog?.let { rec ->
        AlertDialog(
            onDismissRequest = { qrReceiptDialog = null },
            text = { ZraSmartInvoiceReceiptCard(rec) },
            confirmButton = { TextButton(onClick = { qrReceiptDialog = null }) { Text("Done") } },
        )
    }
}
