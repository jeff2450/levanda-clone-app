package com.shopmanager.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier

@Composable
fun CashierScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left: Product Search & Catalog
        Column(modifier = Modifier.weight(1.1f).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    label = { Text("Search name, SKU, or scan barcode (Enter)") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyUp && event.key == Key.Enter) {
                                viewModel.onSearchSubmitted()
                                true
                            } else {
                                false
                            }
                        },
                )
                FilterChip(
                    selected = state.priceTier == PriceTier.RETAIL,
                    onClick = { viewModel.setPriceTier(PriceTier.RETAIL) },
                    label = { Text("Retail") },
                )
                FilterChip(
                    selected = state.priceTier == PriceTier.WHOLESALE,
                    onClick = { viewModel.setPriceTier(PriceTier.WHOLESALE) },
                    label = { Text("Wholesale") },
                )
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.filteredProducts, key = { it.product.id }) { item ->
                    val price = PricingCalculator.resolveUnitPriceTzs(item.product, null, state.priceTier)
                    val stockText = PricingCalculator.formatMilliUnits(item.availableMilliUnits)
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.addToCart(item) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val badge = when {
                                    item.product.isControlled -> " [Controlled]"
                                    item.product.isPrescriptionOnly -> " [Rx]"
                                    else -> ""
                                }
                                Text("${item.product.name}$badge", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "SKU: ${item.product.sku} | Stock: $stockText ${item.product.baseUnit}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Text(
                                "$price TZS / ${item.product.baseUnit}",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        // Right: Cart, Discount & Split Payments
        Card(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Current Cart", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.cart, key = { it.rowId }) { row ->
                            CartLineRow(row = row, viewModel = viewModel)
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CustomerSelectorRow(
                        customers = state.customers,
                        selectedCustomer = state.selectedCustomer,
                        onSelect = viewModel::selectCartCustomer,
                    )

                    if (state.hasRestrictedInCart) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = state.patientName,
                                onValueChange = { viewModel.updateDispensingNotes(it, state.prescriberName, state.prescriptionRef) },
                                label = { Text("Patient (optional)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = state.prescriberName,
                                onValueChange = { viewModel.updateDispensingNotes(state.patientName, it, state.prescriptionRef) },
                                label = { Text("Prescriber (optional)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Subtotal:")
                        Text("${state.subtotalTzs} TZS", fontWeight = FontWeight.Medium)
                    }

                    if (state.session?.role?.canGiveDiscount() == true) {
                        OutlinedTextField(
                            value = state.discountText,
                            onValueChange = viewModel::updateDiscountText,
                            label = { Text("Discount (TZS)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Total Due:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("${state.totalTzs} TZS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Payments", fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = viewModel::addPaymentRow) {
                            Text("+ Split Payment")
                        }
                    }

                    state.payments.forEach { pay ->
                        PaymentInputRow(
                            row = pay,
                            canRemove = state.payments.size > 1,
                            onChange = { method, provider, amt -> viewModel.updatePaymentRow(pay.id, method, provider, amt) },
                            onRemove = { viewModel.removePaymentRow(pay.id) },
                        )
                    }

                    Button(
                        onClick = viewModel::completeSale,
                        enabled = state.cart.isNotEmpty() && !state.isBusy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Complete Sale (${state.totalTzs} TZS)")
                    }
                }
            }
        }
    }

    val receipt = state.lastCompletedSale
    if (receipt != null) {
        AlertDialog(
            onDismissRequest = viewModel::clearLastReceipt,
            title = { Text("Receipt ${receipt.receiptNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Time: ${DesktopViewModel.formatDarTimestamp(receipt.soldAt)}")
                    Text("Tier: ${receipt.priceTier.name}")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    receipt.items.forEach { item ->
                        Text("${item.productName}: ${item.quantity} ${item.unitName} × ${item.unitPrice} = ${item.lineTotal} TZS")
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Total: ${receipt.totalAmount} TZS", fontWeight = FontWeight.Bold)
                    receipt.payments.forEach { p ->
                        val label = p.provider ?: p.method.name
                        Text("Paid ($label): ${p.amount} TZS")
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::clearLastReceipt) { Text("Done") }
            },
        )
    }
}

@Composable
private fun CartLineRow(row: CartRowUi, viewModel: DesktopViewModel) {
    var unitMenuOpen by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(row.productWithStock.product.name, fontWeight = FontWeight.Medium)
                Text("${row.unitPriceTzs} TZS / ${row.selectedUnit?.unitName ?: row.productWithStock.product.baseUnit}", style = MaterialTheme.typography.bodySmall)
            }

            if (row.productWithStock.product.units.isNotEmpty()) {
                OutlinedButton(onClick = { unitMenuOpen = true }) {
                    Text(row.selectedUnit?.unitName ?: row.productWithStock.product.baseUnit)
                }
                DropdownMenu(expanded = unitMenuOpen, onDismissRequest = { unitMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(row.productWithStock.product.baseUnit) },
                        onClick = {
                            unitMenuOpen = false
                            viewModel.updateCartUnit(row.rowId, null)
                        },
                    )
                    row.productWithStock.product.units.forEach { unit ->
                        DropdownMenuItem(
                            text = { Text("${unit.unitName} (×${unit.conversionFactor})") },
                            onClick = {
                                unitMenuOpen = false
                                viewModel.updateCartUnit(row.rowId, unit)
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = row.quantityText,
                onValueChange = { viewModel.updateCartQuantity(row.rowId, it) },
                label = { Text("Qty") },
                singleLine = true,
                modifier = Modifier.width(96.dp),
            )

            Text("${row.lineTotalTzs} TZS", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(88.dp))
            TextButton(onClick = { viewModel.removeCartRow(row.rowId) }) { Text("X") }
        }
    }
}

@Composable
private fun PaymentInputRow(
    row: PaymentRowUi,
    canRemove: Boolean,
    onChange: (PaymentMethod, String, String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = row.method == PaymentMethod.CASH,
            onClick = { onChange(PaymentMethod.CASH, "", row.amountText) },
            label = { Text("Cash") },
        )
        FilterChip(
            selected = row.method == PaymentMethod.MOBILE_MONEY,
            onClick = { onChange(PaymentMethod.MOBILE_MONEY, row.provider.ifBlank { "M-Pesa" }, row.amountText) },
            label = { Text("Mobile") },
        )
        FilterChip(
            selected = row.method == PaymentMethod.CREDIT,
            onClick = { onChange(PaymentMethod.CREDIT, "", row.amountText) },
            label = { Text("Credit") },
        )
        if (row.method == PaymentMethod.MOBILE_MONEY) {
            OutlinedTextField(
                value = row.provider,
                onValueChange = { onChange(row.method, it, row.amountText) },
                label = { Text("Provider") },
                singleLine = true,
                modifier = Modifier.width(110.dp),
            )
        }
        OutlinedTextField(
            value = row.amountText,
            onValueChange = { onChange(row.method, row.provider, it) },
            label = { Text("Amount TZS") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        if (canRemove) {
            TextButton(onClick = onRemove) { Text("X") }
        }
    }
}

@Composable
private fun CustomerSelectorRow(
    customers: List<com.shopmanager.shared.model.Customer>,
    selectedCustomer: com.shopmanager.shared.model.Customer?,
    onSelect: (com.shopmanager.shared.model.Customer?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Customer:", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { open = true }) {
            Text(selectedCustomer?.let { "${it.name} (Bal: ${it.balance} TZS)" } ?: "Walk-in / Select for Credit")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Walk-in Customer") },
                onClick = {
                    open = false
                    onSelect(null)
                },
            )
            customers.forEach { customer ->
                DropdownMenuItem(
                    text = { Text("${customer.name} (Bal: ${customer.balance} TZS)") },
                    onClick = {
                        open = false
                        onSelect(customer)
                    },
                )
            }
        }
    }
}
