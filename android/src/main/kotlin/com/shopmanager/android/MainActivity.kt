package com.shopmanager.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shopmanager.android.data.FileOwnerStateStorage
import com.shopmanager.android.ui.OwnerTab
import com.shopmanager.android.ui.OwnerUiState
import com.shopmanager.android.ui.OwnerViewModel
import com.shopmanager.shared.model.NotificationSettings
import com.shopmanager.shared.network.ShopApiClient
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val storage = FileOwnerStateStorage(File(filesDir, "owner_cache.json"))
        val transport = ShopApiClient()

        setContent {
            val scope = rememberCoroutineScope()
            val viewModel = remember { OwnerViewModel(scope, transport, storage) }

            MaterialTheme {
                OwnerApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun OwnerApp(viewModel: OwnerViewModel) {
    val state by viewModel.uiState.collectAsState()

    Scaffold { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (!state.isSignedIn) {
                OwnerLoginScreen(state = state, viewModel = viewModel)
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Shop Manager Owner", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(state.userName, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = viewModel::refreshAll, enabled = !state.isBusy) {
                                Text("Refresh")
                            }
                            TextButton(onClick = viewModel::signOut) { Text("Sign Out") }
                        }
                    }

                    if (state.errorMessage != null) {
                        Text(state.errorMessage!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
                    } else if (state.statusMessage != null) {
                        Text(state.statusMessage!!, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
                    }

                    val unreadCount = state.notifications.count { it.readAt == null }
                    TabRow(selectedTabIndex = state.activeTab.ordinal) {
                        Tab(selected = state.activeTab == OwnerTab.DASHBOARD, onClick = { viewModel.selectTab(OwnerTab.DASHBOARD) }, text = { Text("Dashboard") })
                        Tab(selected = state.activeTab == OwnerTab.INBOX, onClick = { viewModel.selectTab(OwnerTab.INBOX) }, text = { Text("Inbox ($unreadCount)") })
                        Tab(selected = state.activeTab == OwnerTab.SETTINGS, onClick = { viewModel.selectTab(OwnerTab.SETTINGS) }, text = { Text("Alerts") })
                    }

                    when (state.activeTab) {
                        OwnerTab.DASHBOARD -> OwnerDashboardScreen(state = state, viewModel = viewModel)
                        OwnerTab.INBOX -> OwnerInboxScreen(state = state, viewModel = viewModel)
                        OwnerTab.SETTINGS -> OwnerSettingsScreen(state = state, viewModel = viewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerLoginScreen(state: OwnerUiState, viewModel: OwnerViewModel) {
    var serverUrl by remember { mutableStateOf("http://10.0.2.2:8000") }
    var login by remember { mutableStateOf("owner@shopmanager.local") }
    var password by remember { mutableStateOf("password") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Shop Manager Owner", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (state.errorMessage != null) {
            Text(state.errorMessage, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = { Text("Server URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = login, onValueChange = { login = it }, label = { Text("Email or Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.signIn(serverUrl, login, password) }, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.isBusy) "Signing in..." else "Sign In")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = viewModel::startDemoMode, modifier = Modifier.fillMaxWidth()) {
            Text("Preview Offline Demo")
        }
    }
}

@Composable
private fun OwnerDashboardScreen(state: OwnerUiState, viewModel: OwnerViewModel) {
    val dash = state.dashboard
    if (dash == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No dashboard data yet.")
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.selectedShopId == null,
                    onClick = { viewModel.selectShopFilter(null) },
                    label = { Text("All Shops") },
                )
                dash.shops.forEach { shop ->
                    FilterChip(
                        selected = state.selectedShopId == shop.shopId,
                        onClick = { viewModel.selectShopFilter(shop.shopId) },
                        label = { Text(shop.shopCode) },
                    )
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Totals (${dash.date})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Net Sales: ${dash.combined.netSales} TZS", fontWeight = FontWeight.SemiBold)
                    Text("Net Profit: ${dash.combined.netProfit} TZS", fontWeight = FontWeight.SemiBold)
                    Text("Credit Outstanding: ${dash.combined.creditOutstanding} TZS")
                    Text("Alerts: ${dash.combined.lowStockCount} low stock • ${dash.combined.nearExpiryCount} near-expiry")
                }
            }
        }

        items(dash.shops, key = { it.shopId }) { shop ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${shop.shopName} (${shop.shopCode})", fontWeight = FontWeight.Bold)
                    Text("Last sync: ${OwnerViewModel.formatDarTimestamp(shop.lastSyncAt)}", style = MaterialTheme.typography.bodySmall)
                    Text("Sales (${shop.salesCount}): ${shop.netSales} TZS | Profit: ${shop.netProfit} TZS")
                    Text("Expenses: ${shop.expensesTotal} TZS | Credit: ${shop.creditOutstanding} TZS")
                    Text("Low stock: ${shop.lowStockCount} | Near-expiry: ${shop.nearExpiryCount}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun OwnerInboxScreen(state: OwnerUiState, viewModel: OwnerViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.notifications, key = { it.id }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, fontWeight = if (item.readAt == null) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        if (item.readAt == null) {
                            TextButton(onClick = { viewModel.markNotificationRead(item.id) }) { Text("Mark Read") }
                        }
                    }
                    Text(item.body, style = MaterialTheme.typography.bodyMedium)
                    Text(OwnerViewModel.formatDarTimestamp(item.createdAt), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun OwnerSettingsScreen(state: OwnerUiState, viewModel: OwnerViewModel) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    var thresholdText by remember(state.settings) { mutableStateOf(state.settings.largeSaleThreshold.toString()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SettingSwitchRow("Daily Sales Summary", draft.dailySummaryEnabled) { draft = draft.copy(dailySummaryEnabled = it) } }
        item { SettingSwitchRow("Low Stock Alerts", draft.lowStockEnabled) { draft = draft.copy(lowStockEnabled = it) } }
        item { SettingSwitchRow("Near-Expiry Alerts (Pharmacy)", draft.nearExpiryEnabled) { draft = draft.copy(nearExpiryEnabled = it) } }
        item { SettingSwitchRow("Credit Given & Paid", draft.creditAlertsEnabled) { draft = draft.copy(creditAlertsEnabled = it) } }
        item { SettingSwitchRow("Voids & Refunds", draft.voidRefundEnabled) { draft = draft.copy(voidRefundEnabled = it) } }
        item { SettingSwitchRow("Price Changes", draft.priceChangeEnabled) { draft = draft.copy(priceChangeEnabled = it) } }
        item { SettingSwitchRow("Stock Adjustments", draft.stockAdjustmentEnabled) { draft = draft.copy(stockAdjustmentEnabled = it) } }
        item { SettingSwitchRow("Large Sale Alert", draft.largeSaleEnabled) { draft = draft.copy(largeSaleEnabled = it) } }

        item {
            OutlinedTextField(
                value = thresholdText,
                onValueChange = {
                    val digits = it.filter(Char::isDigit)
                    thresholdText = digits
                    draft = draft.copy(largeSaleThreshold = digits.toLongOrNull() ?: 500_000L)
                },
                label = { Text("Large Sale Threshold (TZS)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { viewModel.updateSettings(draft) }, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()) {
                Text("Save Alert Preferences")
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
