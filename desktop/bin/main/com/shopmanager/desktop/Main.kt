package com.shopmanager.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.shopmanager.desktop.data.CatalogAndStockRepository
import com.shopmanager.desktop.data.CustomersAndCreditRepository
import com.shopmanager.desktop.data.ExpensesAndReportsRepository
import com.shopmanager.desktop.data.SalesRepository
import com.shopmanager.desktop.data.SessionRepository
import com.shopmanager.desktop.data.SyncRepository
import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.desktop.ui.AuditLogScreen
import com.shopmanager.desktop.ui.CashierScreen
import com.shopmanager.desktop.ui.CustomersAndCreditScreen
import com.shopmanager.desktop.ui.DailyReportScreen
import com.shopmanager.desktop.ui.DesktopTab
import com.shopmanager.desktop.ui.DesktopUiState
import com.shopmanager.desktop.ui.DesktopViewModel
import com.shopmanager.desktop.ui.ExpensesScreen
import com.shopmanager.desktop.ui.PharmacyScreen
import com.shopmanager.desktop.ui.SalesHistoryScreen
import com.shopmanager.desktop.ui.StockInScreen
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.network.ShopApiClient

fun main() = application {
    val db = remember { DesktopDatabase("jdbc:sqlite:${DesktopDatabase.defaultFilePath()}") }
    val transport = remember { ShopApiClient() }
    val sessionRepo = remember { SessionRepository(db) }
    val catalogRepo = remember { CatalogAndStockRepository(db) }
    val salesRepo = remember { SalesRepository(db) }
    val customersRepo = remember { CustomersAndCreditRepository(db) }
    val expensesRepo = remember { ExpensesAndReportsRepository(db) }
    val syncRepo = remember { SyncRepository(db, transport, catalogRepo, customersRepo, expensesRepo) }
    val scope = rememberCoroutineScope()
    val viewModel = remember {
        DesktopViewModel(
            scope = scope,
            db = db,
            transport = transport,
            sessionRepo = sessionRepo,
            catalogRepo = catalogRepo,
            salesRepo = salesRepo,
            customersRepo = customersRepo,
            expensesRepo = expensesRepo,
            syncRepo = syncRepo,
        )
    }

    Window(
        onCloseRequest = {
            db.close()
            exitApplication()
        },
        title = "Shop Manager POS",
    ) {
        MaterialTheme {
            DesktopApp(viewModel = viewModel)
        }
    }
}

@Composable
fun DesktopApp(viewModel: DesktopViewModel) {
    val state by viewModel.uiState.collectAsState()
    val session = state.session

    Surface(modifier = Modifier.fillMaxSize()) {
        if (session == null) {
            LoginScreen(state = state, viewModel = viewModel)
        } else {
            val visibleTabs = buildList {
                add(DesktopTab.CASHIER to "Cashier")
                add(DesktopTab.STOCK_IN to "Stock-In")
                add(DesktopTab.CUSTOMERS to "Customers")
                add(DesktopTab.EXPENSES to "Expenses")
                add(DesktopTab.REPORTS to "Reports")
                if (session.shopType == ShopType.PHARMACY) {
                    add(DesktopTab.PHARMACY to "Pharmacy")
                }
                if (session.role.canViewReports()) {
                    add(DesktopTab.AUDIT to "Audit & Backup")
                }
                add(DesktopTab.SALES_HISTORY to "Sales History")
            }
            val selectedIdx = visibleTabs.indexOfFirst { it.first == state.activeTab }.coerceAtLeast(0)

            Column(modifier = Modifier.fillMaxSize()) {
                TopStatusBar(state = state, viewModel = viewModel)

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                } else if (state.statusMessage != null) {
                    Text(
                        text = state.statusMessage!!,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                ScrollableTabRow(selectedTabIndex = selectedIdx, edgePadding = 8.dp) {
                    visibleTabs.forEach { (tab, label) ->
                        Tab(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            text = { Text(label) },
                        )
                    }
                }

                when (state.activeTab) {
                    DesktopTab.CASHIER -> CashierScreen(state = state, viewModel = viewModel)
                    DesktopTab.STOCK_IN -> StockInScreen(state = state, viewModel = viewModel)
                    DesktopTab.CUSTOMERS -> CustomersAndCreditScreen(state = state, viewModel = viewModel)
                    DesktopTab.EXPENSES -> ExpensesScreen(state = state, viewModel = viewModel)
                    DesktopTab.REPORTS -> DailyReportScreen(state = state, viewModel = viewModel)
                    DesktopTab.PHARMACY -> PharmacyScreen(state = state)
                    DesktopTab.AUDIT -> AuditLogScreen(state = state, viewModel = viewModel)
                    DesktopTab.SALES_HISTORY -> SalesHistoryScreen(state = state, viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun TopStatusBar(state: DesktopUiState, viewModel: DesktopViewModel) {
    val session = state.session ?: return
    val sync = state.syncStatus
    val onlineLabel = if (sync.isSyncing) "Syncing..." else if (sync.isOnline) "Online" else "Offline"
    var shopMenuOpen by remember { mutableStateOf(false) }

    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text("${session.shopName} (${session.shopCode}-${session.deviceCode})", fontWeight = FontWeight.Bold)
                    Text("${session.userName} • Role: ${session.role.name} • ${session.shopType.name}", style = MaterialTheme.typography.bodySmall)
                }
                if (session.availableShops.size > 1) {
                    OutlinedButton(onClick = { shopMenuOpen = true }) {
                        Text("Switch Shop")
                    }
                    DropdownMenu(expanded = shopMenuOpen, onDismissRequest = { shopMenuOpen = false }) {
                        session.availableShops.forEach { shop ->
                            DropdownMenuItem(
                                text = { Text("${shop.name} (${shop.code})") },
                                onClick = {
                                    shopMenuOpen = false
                                    viewModel.switchShop(shop)
                                },
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "$onlineLabel | Pending: ${sync.pendingOutboxCount} | Last sync: ${DesktopViewModel.formatDarTimestamp(sync.lastSyncAtIso)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = viewModel::triggerSync, enabled = !sync.isSyncing) {
                    Text("Sync Now")
                }
                TextButton(onClick = viewModel::logout) {
                    Text("Sign Out")
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(state: DesktopUiState, viewModel: DesktopViewModel) {
    var baseUrl by remember { mutableStateOf("http://127.0.0.1:8000") }
    var login by remember { mutableStateOf("owner@shopmanager.local") }
    var password by remember { mutableStateOf("password") }
    var deviceCode by remember { mutableStateOf("POS01") }
    var demoRole by remember { mutableStateOf(ShopRole.OWNER) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card(modifier = Modifier.width(480.dp)) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Shop Manager POS (v1.0)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Sign in to your Laravel sync server, or start offline demo mode.", style = MaterialTheme.typography.bodySmall)

                if (state.errorMessage != null) {
                    Text(state.errorMessage, color = MaterialTheme.colorScheme.error)
                }

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Server URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = login,
                    onValueChange = { login = it },
                    label = { Text("Email or Phone") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = deviceCode,
                    onValueChange = { deviceCode = it },
                    label = { Text("Device Code (e.g. POS01)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = { viewModel.loginOnline(baseUrl, login, password, deviceCode) },
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.isBusy) "Signing in..." else "Sign In & Sync")
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = demoRole == ShopRole.OWNER, onClick = { demoRole = ShopRole.OWNER }, label = { Text("Owner") })
                    FilterChip(selected = demoRole == ShopRole.MANAGER, onClick = { demoRole = ShopRole.MANAGER }, label = { Text("Manager") })
                    FilterChip(selected = demoRole == ShopRole.PHARMACIST, onClick = { demoRole = ShopRole.PHARMACIST }, label = { Text("Pharmacist") })
                    FilterChip(selected = demoRole == ShopRole.CASHIER, onClick = { demoRole = ShopRole.CASHIER }, label = { Text("Cashier") })
                }
                OutlinedButton(
                    onClick = { viewModel.startOfflineDemoSession(demoRole) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start Offline Demo (${demoRole.name})")
                }
            }
        }
    }
}
