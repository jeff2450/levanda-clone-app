package com.shopmanager.desktop.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.toLocalDateTime
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.model.SaleRecord

@Composable
fun StockInScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    val canManageStock = state.session?.role?.canManageStock() == true
    var selectedProductId by remember(state.allProducts) {
        mutableStateOf(state.allProducts.firstOrNull()?.product?.id ?: "")
    }
    var menuOpen by remember { mutableStateOf(false) }
    var qtyText by remember { mutableStateOf("10") }
    var unitCostText by remember { mutableStateOf("") }
    var supplierText by remember { mutableStateOf("") }
    var reasonText by remember { mutableStateOf("Restock") }
    var batchNumberText by remember { mutableStateOf("") }
    var expiryDateText by remember { mutableStateOf("") }
    var nearExpiryDays by remember { mutableStateOf(90) }
    var expiryMenuOpen by remember { mutableStateOf(false) }
    val pharmacyShop = state.session?.shopType == com.shopmanager.shared.model.ShopType.PHARMACY

    val selected = state.allProducts.firstOrNull { it.product.id == selectedProductId }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Stock-In", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        if (!canManageStock) {
            Text(
                "Only Owner, Manager, or Pharmacist roles can record stock-in.",
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { menuOpen = true }) {
                            Text(selected?.product?.name ?: "Select Product")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            state.allProducts.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text("${item.product.name} (${item.product.baseUnit})") },
                                    onClick = {
                                        selectedProductId = item.product.id
                                        unitCostText = item.product.costPrice.toString()
                                        menuOpen = false
                                    },
                                )
                            }
                        }
                        if (selected != null) {
                            Text(
                                "Current stock: ${PricingCalculator.formatMilliUnits(selected.availableMilliUnits)} ${selected.product.baseUnit}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it },
                            label = { Text("Quantity (${selected?.product?.baseUnit ?: "unit"})") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = unitCostText,
                            onValueChange = { unitCostText = it.filter(Char::isDigit) },
                            label = { Text("Unit Cost (TZS, optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (pharmacyShop) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = batchNumberText,
                                onValueChange = { batchNumberText = it },
                                label = { Text("Batch number") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = expiryDateText,
                                onValueChange = { expiryDateText = it },
                                label = { Text("Expiry date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = supplierText,
                            onValueChange = { supplierText = it },
                            label = { Text("Supplier Name (optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = reasonText,
                            onValueChange = { reasonText = it },
                            label = { Text("Reason") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Button(
                        onClick = {
                            if (selectedProductId.isNotBlank()) {
                                viewModel.recordStockIn(selectedProductId, qtyText, unitCostText, supplierText, reasonText, batchNumberText, expiryDateText)
                            }
                        },
                        enabled = selectedProductId.isNotBlank() && !state.isBusy,
                    ) {
                        Text("Save Stock-In")
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Current Stock Levels", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (pharmacyShop) {
                OutlinedButton(onClick = { expiryMenuOpen = true }) { Text("Expiry alerts: $nearExpiryDays days") }
                DropdownMenu(expanded = expiryMenuOpen, onDismissRequest = { expiryMenuOpen = false }) {
                    listOf(30, 60, 90, 180).forEach { days ->
                        DropdownMenuItem(text = { Text("$days days") }, onClick = { nearExpiryDays = days; expiryMenuOpen = false })
                    }
                }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.allProducts, key = { it.product.id }) { item ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${item.product.name} (${item.product.sku})")
                            Text("${PricingCalculator.formatMilliUnits(item.availableMilliUnits)} ${item.product.baseUnit}", fontWeight = FontWeight.Bold)
                        }
                        state.batches.filter { it.productId == item.product.id }.forEach { batch ->
                            val today = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.of("Africa/Dar_es_Salaam")).date
                            val expDate = kotlinx.datetime.LocalDate.parse(batch.expiryDate)
                            val daysToExpiry = expDate.toEpochDays() - today.toEpochDays()
                            Text(
                                "Batch ${batch.batchNumber} · expires ${batch.expiryDate} · ${batch.quantity} ${item.product.baseUnit}${if (daysToExpiry in 0..nearExpiryDays) " · EXPIRING SOON" else if (daysToExpiry < 0) " · EXPIRED — BLOCKED" else ""}",
                                color = if (daysToExpiry <= nearExpiryDays) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SalesHistoryScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    val canVoid = state.session?.role?.canVoidSale() == true
    val voidedIds = remember(state.salesHistory) {
        state.salesHistory.mapNotNull { it.voidedSaleId }.toSet()
    }
    var saleToVoid by remember { mutableStateOf<SaleRecord?>(null) }
    var voidReason by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sales History", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.salesHistory, key = { it.id }) { sale ->
                val isVoided = sale.id in voidedIds
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${sale.receiptNumber} (${sale.status}${if (isVoided) " - VOIDED" else ""})",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${DesktopViewModel.formatDarTimestamp(sale.soldAt)} | ${if (sale.synced) "Synced" else "Pending sync"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!sale.voidReason.isNullOrBlank()) {
                                Text("Reason: ${sale.voidReason}", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${sale.totalAmount} TZS", fontWeight = FontWeight.Bold)
                            if (canVoid && sale.status == "completed" && !isVoided) {
                                OutlinedButton(onClick = {
                                    saleToVoid = sale
                                    voidReason = ""
                                }) {
                                    Text("Void")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val target = saleToVoid
    if (target != null) {
        AlertDialog(
            onDismissRequest = { saleToVoid = null },
            title = { Text("Void ${target.receiptNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This appends reversing stock and payment entries. Enter a mandatory reason:")
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = voidReason,
                        onValueChange = { voidReason = it },
                        label = { Text("Reason (min 3 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.voidSale(target.id, voidReason)
                        saleToVoid = null
                    },
                    enabled = voidReason.trim().length >= 3,
                ) {
                    Text("Confirm Void")
                }
            },
            dismissButton = {
                TextButton(onClick = { saleToVoid = null }) { Text("Cancel") }
            },
        )
    }
}
