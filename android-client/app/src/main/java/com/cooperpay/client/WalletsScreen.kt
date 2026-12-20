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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooperpay.sdk.CooperBorder
import com.cooperpay.sdk.CooperError
import com.cooperpay.sdk.CooperErrorSoft
import com.cooperpay.sdk.CooperGreen
import com.cooperpay.sdk.CooperGreenSoft
import com.cooperpay.sdk.CooperMuted
import com.cooperpay.sdk.CooperOrange
import com.cooperpay.sdk.CooperPayClient
import com.cooperpay.sdk.MerchantWallet
import kotlinx.coroutines.launch

@Composable
fun WalletsScreen(client: CooperPayClient) {
    val scope = rememberCoroutineScope()
    var wallets by remember { mutableStateOf<List<MerchantWallet>>(emptyList()) }
    var destWallet by remember { mutableStateOf("MERCHANT_PAYOUT") }
    var xferAmount by remember { mutableStateOf("200.00") }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            error = null
            runCatching { client.getWalletBalances() }
                .onSuccess { wallets = it }
                .onFailure { error = it.message }
        }
    }

    LaunchedEffect(client) { refresh() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Wallets & Balances", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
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

        items(wallets) { w ->
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CooperBorder),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(w.walletType.replace("_", " "), fontWeight = FontWeight.Bold)
                        Text(w.currency, color = CooperOrange, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "${w.currency} ${"%.2f".format(w.availableBalance)}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = CooperOrange,
                    )
                    Text(
                        text = "Actual: ${"%.2f".format(w.actualBalance)} • Uncleared: ${"%.2f".format(w.unclearedBalance)} • Reserve: ${"%.2f".format(w.reserveBalance)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CooperMuted,
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CooperBorder),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Transfer From Collection Wallet (ZMW)", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = destWallet == "MERCHANT_PAYOUT",
                            onClick = { destWallet = "MERCHANT_PAYOUT" },
                            label = { Text("To Payout") },
                        )
                        FilterChip(
                            selected = destWallet == "SERVICE_PAYMENTS",
                            onClick = { destWallet = "SERVICE_PAYMENTS" },
                            label = { Text("To Service Pay") },
                        )
                    }
                    OutlinedTextField(
                        value = xferAmount,
                        onValueChange = { xferAmount = it },
                        label = { Text("Amount (ZMW)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val amt = xferAmount.toDoubleOrNull() ?: return@Button
                            scope.launch {
                                error = null
                                notice = null
                                runCatching {
                                    client.transferWalletFunds(
                                        currency = "ZMW",
                                        sourceWallet = "MERCHANT_COLLECTION",
                                        destWallet = destWallet,
                                        amountMinor = (amt * 100).toLong(),
                                        reference = "Android wallet provisioning",
                                    )
                                }.onSuccess {
                                    notice = it
                                    refresh()
                                }.onFailure { error = it.message }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Execute Wallet Transfer") }
                }
            }
        }
    }
}
