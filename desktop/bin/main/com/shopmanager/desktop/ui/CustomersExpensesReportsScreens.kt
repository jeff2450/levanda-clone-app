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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.PaymentMethod

@Composable
fun CustomersAndCreditScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    var nameText by remember { mutableStateOf("") }
    var phoneText by remember { mutableStateOf("") }
    var notesText by remember { mutableStateOf("") }
    var paymentCustomer by remember { mutableStateOf<Customer?>(null) }
    var payMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var payProvider by remember { mutableStateOf("M-Pesa") }
    var payAmountText by remember { mutableStateOf("") }
    var payReason by remember { mutableStateOf("Credit payment") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Customers & Credit Ledger", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Customer Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1.2f),
                )
                OutlinedTextField(
                    value = phoneText,
                    onValueChange = { phoneText = it },
                    label = { Text("Phone") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Notes") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        viewModel.createCustomer(nameText, phoneText, notesText)
                        nameText = ""
                        phoneText = ""
                        notesText = ""
                    },
                    enabled = nameText.isNotBlank() && !state.isBusy,
                ) {
                    Text("Add Customer")
                }
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.customers, key = { it.id }) { customer ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(customer.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${customer.phone ?: "No phone"}${customer.notes?.let { " • $it" } ?: ""}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                "Balance: ${customer.balance} TZS",
                                fontWeight = FontWeight.Bold,
                                color = if (customer.balance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                            OutlinedButton(onClick = { viewModel.openCustomerStatement(customer) }) {
                                Text("Statement")
                            }
                            Button(onClick = {
                                paymentCustomer = customer
                                payMethod = PaymentMethod.CASH
                                payAmountText = customer.balance.coerceAtLeast(0L).toString()
                            }) {
                                Text("Collect Payment")
                            }
                        }
                    }
                }
            }
        }
    }

    val target = paymentCustomer
    if (target != null) {
        AlertDialog(
            onDismissRequest = { paymentCustomer = null },
            title = { Text("Credit Payment — ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Current derived balance: ${target.balance} TZS")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = payMethod == PaymentMethod.CASH,
                            onClick = { payMethod = PaymentMethod.CASH },
                            label = { Text("Cash") },
                        )
                        FilterChip(
                            selected = payMethod == PaymentMethod.MOBILE_MONEY,
                            onClick = { payMethod = PaymentMethod.MOBILE_MONEY },
                            label = { Text("Mobile Money") },
                        )
                    }
                    if (payMethod == PaymentMethod.MOBILE_MONEY) {
                        OutlinedTextField(
                            value = payProvider,
                            onValueChange = { payProvider = it },
                            label = { Text("Provider (e.g. M-Pesa)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = payAmountText,
                        onValueChange = { payAmountText = it.filter(Char::isDigit) },
                        label = { Text("Amount (TZS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = payReason,
                        onValueChange = { payReason = it },
                        label = { Text("Note / Reference") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.recordCreditPayment(target.id, payMethod, payProvider, payAmountText, payReason)
                        paymentCustomer = null
                    },
                    enabled = (payAmountText.toLongOrNull() ?: 0L) > 0L,
                ) {
                    Text("Save Payment")
                }
            },
            dismissButton = {
                TextButton(onClick = { paymentCustomer = null }) { Text("Cancel") }
            },
        )
    }

    val stmtCustomer = state.statementCustomer
    if (stmtCustomer != null) {
        AlertDialog(
            onDismissRequest = viewModel::closeCustomerStatement,
            title = { Text("Statement — ${stmtCustomer.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.statementRows.isEmpty()) {
                        Text("No credit entries recorded yet.")
                    } else {
                        state.statementRows.forEach { row ->
                            Text(
                                "${DesktopViewModel.formatDarTimestamp(row.entry.createdAt)} | ${row.entry.entryType.name} | ${row.entry.amount} TZS | Bal: ${row.runningBalanceTzs} TZS",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!row.entry.reason.isNullOrBlank()) {
                                Text("  ${row.entry.reason}", style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::closeCustomerStatement) { Text("Close") }
            },
        )
    }
}

@Composable
fun ExpensesScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    val canRecord = state.session?.role?.canRecordExpense() == true
    var categoryText by remember { mutableStateOf("Transport") }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Shop Expenses", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        if (!canRecord) {
            Text(
                "Only Owner, Manager, or Pharmacist roles can record shop expenses.",
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = categoryText,
                        onValueChange = { categoryText = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter(Char::isDigit) },
                        label = { Text("Amount (TZS)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f),
                    )
                    Button(
                        onClick = {
                            viewModel.recordExpense(categoryText, amountText, noteText)
                            amountText = ""
                            noteText = ""
                        },
                        enabled = categoryText.isNotBlank() && (amountText.toLongOrNull() ?: 0L) > 0L && !state.isBusy,
                    ) {
                        Text("Save Expense")
                    }
                }
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.expenses, key = { it.id }) { expense ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(expense.category, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${DesktopViewModel.formatDarTimestamp(expense.spentAt)}${expense.note?.let { " • $it" } ?: ""}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("${expense.amount} TZS", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun DailyReportScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    val canViewReports = state.session?.role?.canViewReports() == true
    val report = state.dailyReport

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Daily Shop Report (EAT)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.reportDateYmd,
                    onValueChange = viewModel::changeReportDate,
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                )
                if (canViewReports && report != null) {
                    Button(onClick = viewModel::exportDailyReportCsv) {
                        Text("Export CSV")
                    }
                }
            }
        }

        if (!canViewReports) {
            Text(
                "Only Owner or Manager roles can view full shop profit reports.",
                color = MaterialTheme.colorScheme.error,
            )
            return
        }

        if (report == null) {
            Text("No report loaded.")
            return
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReportMetricCard("Net Sales", "${report.netSales} TZS", "Gross ${report.grossSales} - Voids ${report.voidsTotal}", Modifier.weight(1f))
            ReportMetricCard("COGS", "${report.cogs} TZS", "${report.salesCount} sales, ${report.voidCount} voids", Modifier.weight(1f))
            ReportMetricCard("Gross Profit", "${report.grossProfit} TZS", "Net sales minus COGS", Modifier.weight(1f))
            ReportMetricCard("Expenses", "${report.expensesTotal} TZS", "Recorded shop expenses", Modifier.weight(1f))
            ReportMetricCard("Net Profit", "${report.netProfit} TZS", "Gross profit minus expenses", Modifier.weight(1f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReportMetricCard("Cash Collected", "${report.cashCollected} TZS", "Sales + credit payments", Modifier.weight(1f))
            ReportMetricCard("Mobile Money", "${report.mobileMoneyCollected} TZS", "Sales + credit payments", Modifier.weight(1f))
            ReportMetricCard("Credit Given", "${report.creditGiven} TZS", "Net new credit", Modifier.weight(1f))
            ReportMetricCard("Credit Collected", "${report.creditCollected} TZS", "Debt payments received", Modifier.weight(1f))
        }

        Spacer(Modifier.height(4.dp))
        Text("Per-Cashier Totals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(report.cashierTotals, key = { it.cashierId }) { row ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${row.cashierName} (${row.salesCount} sales)")
                        Text("${row.netSales} TZS", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}
