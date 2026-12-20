package com.cooperpay.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooperpay.sdk.CooperPayCheckoutSheet
import com.cooperpay.sdk.CooperPayClient

@Composable
fun CheckoutScreen(client: CooperPayClient) {
    var amountText by remember { mutableStateOf("400.00") }
    var currency by remember { mutableStateOf("ZMW") }
    var description by remember { mutableStateOf("Order #CP-2026") }
    var customerName by remember { mutableStateOf("Chanda Mwansa") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Customer Checkout",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount") },
                modifier = Modifier.weight(1.4f),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = currency == "ZMW", onClick = { currency = "ZMW" }, label = { Text("ZMW") })
                    FilterChip(selected = currency == "USD", onClick = { currency = "USD" }, label = { Text("USD") })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = customerName,
                onValueChange = { customerName = it },
                label = { Text("Customer") },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Order Ref") },
                modifier = Modifier.weight(1f),
            )
        }

        CooperPayCheckoutSheet(
            client = client,
            amount = amountText.toDoubleOrNull() ?: 400.0,
            currency = currency,
            description = description,
            customerName = customerName,
        )
        Spacer(Modifier.height(16.dp))
    }
}
