package com.cooperpay.client

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import com.cooperpay.sdk.CooperBorder
import com.cooperpay.sdk.CooperError
import com.cooperpay.sdk.CooperErrorSoft
import com.cooperpay.sdk.CooperGreen
import com.cooperpay.sdk.CooperGreenSoft
import com.cooperpay.sdk.CooperMuted
import com.cooperpay.sdk.CooperOrange
import com.cooperpay.sdk.CooperOrangeDeep
import com.cooperpay.sdk.CooperPayClient
import com.cooperpay.sdk.MerchantProfile
import com.cooperpay.sdk.MerchantSummary
import com.cooperpay.sdk.ProvisionedKeys
import com.cooperpay.sdk.RegisterMerchantPayload
import com.cooperpay.sdk.ZraSmartInvoiceInput
import kotlinx.coroutines.launch

@Composable
fun MerchantsScreen(
    client: CooperPayClient,
    onApplyKeys: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var merchants by remember { mutableStateOf<List<MerchantSummary>>(emptyList()) }
    var selectedProfile by remember { mutableStateOf<MerchantProfile?>(null) }
    var generatedKeys by remember { mutableStateOf<ProvisionedKeys?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var noticeMsg by remember { mutableStateOf<String?>(null) }

    fun loadList() {
        scope.launch {
            errorMsg = null
            runCatching { client.listMerchants(search) }
                .onSuccess { merchants = it }
                .onFailure { errorMsg = it.message }
        }
    }

    LaunchedEffect(client) { loadList() }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = CooperOrange,
                contentColor = Color.White,
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Merchant")
            }
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Merchants", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row {
                    IconButton(onClick = { loadList() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    Button(onClick = { showAddDialog = true }) {
                        Text("+ Add Merchant")
                    }
                }
            }

            errorMsg?.let { err ->
                Card(colors = CardDefaults.cardColors(containerColor = CooperErrorSoft), modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = CooperError, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            noticeMsg?.let { ok ->
                Card(colors = CardDefaults.cardColors(containerColor = CooperGreenSoft), modifier = Modifier.fillMaxWidth()) {
                    Text(ok, color = CooperGreen, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            generatedKeys?.let { keys ->
                Card(
                    border = BorderStroke(1.5.dp, CooperOrange),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("New Keys Generated (Copy Now)", fontWeight = FontWeight.Bold, color = CooperOrangeDeep)
                        Text("PK: ${keys.publicKey}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        keys.secretKey?.let { sk ->
                            Text("SK: $sk", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = CooperOrangeDeep)
                            Button(onClick = {
                                onApplyKeys(keys.publicKey, sk)
                                noticeMsg = "Switched app API credentials to this merchant!"
                                generatedKeys = null
                            }) {
                                Text("Use These Keys in App")
                            }
                        }
                    }
                }
            }

            if (selectedProfile != null) {
                val p = selectedProfile!!
                Card(
                    border = BorderStroke(1.dp, CooperBorder),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(p.businessName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("${p.merchantCode} • TPIN ${p.zraTpin} • ${p.status}", style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                            }
                            TextButton(onClick = { selectedProfile = null }) { Text("Back") }
                        }
                        if (p.status != "SANDBOX_APPROVED" && p.status != "APPROVED_LIVE") {
                            Button(onClick = {
                                scope.launch {
                                    runCatching { client.approveMerchantSandbox(p.id) }
                                        .onSuccess {
                                            noticeMsg = "Merchant approved for Sandbox!"
                                            selectedProfile = client.getMerchant(p.id)
                                            loadList()
                                        }
                                        .onFailure { errorMsg = it.message }
                                }
                            }) { Text("Approve for Sandbox") }
                        }
                        p.accounts.forEach { acc ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFAF6)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(acc.accountName, fontWeight = FontWeight.SemiBold)
                                        Text("${acc.channelType} • ZRA Branch ${acc.zraBranchId}", style = MaterialTheme.typography.labelSmall, color = CooperMuted)
                                    }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            runCatching { client.generateNewKeys(p.id, acc.id) }
                                                .onSuccess { generatedKeys = it }
                                                .onFailure { errorMsg = it.message }
                                        }
                                    }) { Text("Rotate Keys") }
                                }
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search business name, TPIN, email...") },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(onClick = { loadList() }) { Text("Go") }
                    },
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(merchants, key = { it.id }) { m ->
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
                                    Text(m.businessName, fontWeight = FontWeight.Bold)
                                    Text("TPIN: ${m.zraTpin} • ${m.contactEmail}", style = MaterialTheme.typography.bodySmall, color = CooperMuted)
                                    Text(m.status, style = MaterialTheme.typography.labelSmall, color = CooperOrangeDeep, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        runCatching { client.getMerchant(m.id) }
                                            .onSuccess { selectedProfile = it }
                                            .onFailure { errorMsg = it.message }
                                    }
                                }) { Text("Manage") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddMerchantDialog(
            client = client,
            onDismiss = { showAddDialog = false },
            onCreated = { profile ->
                showAddDialog = false
                noticeMsg = "Merchant \"${profile.businessName}\" onboarded!"
                selectedProfile = profile
                loadList()
            },
        )
    }
}

@Composable
private fun AddMerchantDialog(
    client: CooperPayClient,
    onDismiss: () -> Unit,
    onCreated: (MerchantProfile) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var businessName by remember { mutableStateOf("") }
    var zraTpin by remember { mutableStateOf("100${(1000000..9999999).random()}") }
    var contactName by remember { mutableStateOf("") }
    var contactEmail by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("0971234567") }
    var address by remember { mutableStateOf("Plot 14 Cairo Road") }
    var province by remember { mutableStateOf("Lusaka") }
    var district by remember { mutableStateOf("Lusaka") }
    var accountName by remember { mutableStateOf("Mobile Checkout") }
    var zraEnabled by remember { mutableStateOf(true) }
    var autoApprove by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add New Merchant", fontWeight = FontWeight.Bold, color = CooperOrangeDeep) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                error?.let { Text(it, color = CooperError, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(value = businessName, onValueChange = { businessName = it }, label = { Text("Business Name *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = zraTpin, onValueChange = { zraTpin = it }, label = { Text("ZRA TPIN (10 digits) *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactName, onValueChange = { contactName = it }, label = { Text("Contact Full Name *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactEmail, onValueChange = { contactEmail = it }, label = { Text("Contact Email *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactPhone, onValueChange = { contactPhone = it }, label = { Text("Zambian Phone (+260 / 09x) *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Physical Address *") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = province, onValueChange = { province = it }, label = { Text("Province") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text("District") }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = accountName, onValueChange = { accountName = it }, label = { Text("Default Account Name *") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("ZRA Smart Invoice", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = zraEnabled, onCheckedChange = { zraEnabled = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-Approve Sandbox", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = autoApprove, onCheckedChange = { autoApprove = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        runCatching {
                            val created = client.registerMerchant(
                                RegisterMerchantPayload(
                                    businessName = businessName.trim(),
                                    zraTpin = zraTpin.trim(),
                                    contactFullName = contactName.trim(),
                                    contactEmail = contactEmail.trim(),
                                    contactPhone = contactPhone.trim(),
                                    physicalAddress = address.trim(),
                                    province = province.trim(),
                                    district = district.trim(),
                                    defaultAccountName = accountName.trim().ifBlank { "Mobile Checkout" },
                                    zraSmartInvoice = ZraSmartInvoiceInput(enabled = zraEnabled, vatRegistered = zraEnabled),
                                ),
                            )
                            if (autoApprove) {
                                client.approveMerchantSandbox(created.id)
                                client.getMerchant(created.id)
                            } else {
                                created
                            }
                        }.onSuccess { onCreated(it) }
                            .onFailure { error = it.message }
                        busy = false
                    }
                },
            ) { Text(if (busy) "Creating..." else "Create Merchant") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
