package com.shopmanager.shared.domain

import kotlinx.datetime.LocalDate

data class StockBatch(
    val id: String,
    val productId: String,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val availableMilliUnits: Long,
)

data class BatchAllocation(
    val batchId: String?,
    val batchNumber: String,
    val allocatedMilliUnits: Long,
)

/**
 * Pharmacy FEFO (First Expired, First Out) selector.
 * Never allocates expired batches (expiryDate <= today is blocked).
 */
object FefoSelector {
    fun allocate(
        batches: List<StockBatch>,
        requiredMilliUnits: Long,
        today: LocalDate,
    ): List<BatchAllocation> {
        require(requiredMilliUnits > 0L) { "Required quantity must be positive." }

        val eligible = batches
            .filter { it.expiryDate > today && it.availableMilliUnits > 0L }
            .sortedBy { it.expiryDate }

        var remaining = requiredMilliUnits
        val allocations = mutableListOf<BatchAllocation>()

        for (batch in eligible) {
            if (remaining <= 0L) break
            val take = minOf(remaining, batch.availableMilliUnits)
            allocations += BatchAllocation(
                batchId = batch.id,
                batchNumber = batch.batchNumber,
                allocatedMilliUnits = take,
            )
            remaining -= take
        }

        check(remaining == 0L) {
            "Insufficient unexpired batch stock: short by ${PricingCalculator.formatMilliUnits(remaining)} units."
        }

        return allocations
    }
}
