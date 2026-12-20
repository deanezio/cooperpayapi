package com.cooperpay.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooperpay.sdk.CooperOrange
import com.cooperpay.sdk.CooperPayClient
import com.cooperpay.sdk.CooperPayConfig
import com.cooperpay.sdk.CooperPayTheme

private enum class AppDestination(val label: String, val icon: ImageVector) {
    CHECKOUT("Pay", Icons.Default.CreditCard),
    MERCHANTS("Merchants", Icons.Default.Store),
    WALLETS("Wallets", Icons.Default.AccountBalanceWallet),
    ACTIVITY("Ledger & ZRA", Icons.AutoMirrored.Filled.ReceiptLong),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CooperPayTheme {
                CooperPayAppRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CooperPayAppRoot() {
    var config by remember { mutableStateOf(CooperPayConfig()) }
    val client = remember(config) { CooperPayClient(config) }
    var destination by remember { mutableStateOf(AppDestination.CHECKOUT) }
    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Cooper Pay", fontWeight = FontWeight.ExtraBold, color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = CooperOrange,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Gateway Settings")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                AppDestination.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = destination == tab,
                        onClick = { destination = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (destination) {
                AppDestination.CHECKOUT -> CheckoutScreen(client = client)
                AppDestination.MERCHANTS -> MerchantsScreen(
                    client = client,
                    onApplyKeys = { pk, sk ->
                        config = config.copy(publicKey = pk, secretKey = sk)
                    },
                )
                AppDestination.WALLETS -> WalletsScreen(client = client)
                AppDestination.ACTIVITY -> ActivityAndZraScreen(client = client)
            }
        }
    }

    if (showSettings) {
        GatewaySettingsDialog(
            current = config,
            onDismiss = { showSettings = false },
            onSave = {
                config = it
                showSettings = false
            },
        )
    }
}

@Composable
private fun GatewaySettingsDialog(
    current: CooperPayConfig,
    onDismiss: () -> Unit,
    onSave: (CooperPayConfig) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(current.baseUrl) }
    var publicKey by remember { mutableStateOf(current.publicKey) }
    var secretKey by remember { mutableStateOf(current.secretKey) }
    var adminKey by remember { mutableStateOf(current.adminApiKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gateway Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (10.0.2.2 for Emulator)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = publicKey,
                    onValueChange = { publicKey = it },
                    label = { Text("Public Key") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = secretKey,
                    onValueChange = { secretKey = it },
                    label = { Text("Secret Key") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = adminKey,
                    onValueChange = { adminKey = it },
                    label = { Text("Compliance Admin Key") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    CooperPayConfig(
                        baseUrl = baseUrl.trim(),
                        publicKey = publicKey.trim(),
                        secretKey = secretKey.trim(),
                        adminApiKey = adminKey.trim(),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
