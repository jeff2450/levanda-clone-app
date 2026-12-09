package com.shopmanager.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

@Composable
fun PharmacyScreen(state: DesktopUiState) {
    var windowDays by remember { mutableStateOf(90) }
    val todayDar = remember {
        Clock.System.now().toLocalDateTime(TimeZone.of("Africa/Dar_es_Salaam")).date
    }
    val cutoff = remember(windowDays, todayDar) {
        todayDar.plus(windowDays, DateTimeUnit.DAY)
    }
    val productNames = remember(state.allProducts) {
        state.allProducts.associate { it.product.id to it.product.name }
    }
    val visibleBatches = remember(state.batches, cutoff) {
        state.batches.filter {
            runCatching { LocalDate.parse(it.expiryDate) <= cutoff }.getOrDefault(false)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Pharmacy Batches & Dispensing Log (FEFO)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 90, 3650).forEach { days ->
                    FilterChip(
                        selected = windowDays == days,
                        onClick = { windowDays = days },
                        label = { Text(if (days >= 3650) "All Batches" else "<= $days days") },
                    )
                }
            }
        }

        Text("Batches (${visibleBatches.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(visibleBatches, key = { it.id }) { batch ->
                val expired = runCatching { LocalDate.parse(batch.expiryDate) <= todayDar }.getOrDefault(false)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("${productNames[batch.productId] ?: batch.productId} — Batch ${batch.batchNumber}", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Expiry: ${batch.expiryDate}${if (expired) " (EXPIRED - BLOCKED)" else ""}",
                                color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("Qty: ${batch.quantity}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Text("Restricted Dispensing Log (${state.dispensingLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.dispensingLogs, key = { it.id }) { log ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("${log.productName} • Qty: ${log.quantity} • Batch: ${log.batchNumber ?: "N/A"}", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${DesktopViewModel.formatDarTimestamp(log.dispensedAt)} | Patient: ${log.patientName ?: "-"} | Prescriber: ${log.prescriberName ?: "-"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AuditLogScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Audit Log & Local Backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Button(onClick = viewModel::exportLocalDatabaseBackup) {
                Text("Export Local DB Backup")
            }
        }

        if (state.session?.role?.canViewReports() != true) {
            Text("Only Owner or Manager roles can view audit logs.", color = MaterialTheme.colorScheme.error)
            return
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.auditLogs, key = { it.id }) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("${entry.action} (${entry.entityType}: ${entry.entityId})", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${DesktopViewModel.formatDarTimestamp(entry.createdAt)} • User #${entry.userId}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (!entry.detailsJson.isNullOrBlank()) {
                            Text(entry.detailsJson!!, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
