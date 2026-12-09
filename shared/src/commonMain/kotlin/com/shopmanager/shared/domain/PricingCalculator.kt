package com.shopmanager.shared.domain

import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.ProductUnit
import kotlin.math.roundToLong

/**
 * Computes integer TZS line totals and base-unit quantities (3 decimal places).
 */
object PricingCalculator {
    private const val SCALE = 1000L

    /**
     * Parses a decimal quantity string (up to 3 decimal places) into milli-units.
     */
    fun parseMilliUnits(quantity: String): Long {
        val trimmed = quantity.trim()
        require(trimmed.isNotEmpty() && !trimmed.startsWith("-")) {
            "Quantity must be a positive decimal: $quantity"
        }
        val parts = trimmed.split('.')
        require(parts.size <= 2) { "Invalid quantity format: $quantity" }
        val whole = parts[0].toLong()
        val fracStr = if (parts.size == 2) parts[1].padEnd(3, '0').take(3) else "000"
        return whole * SCALE + fracStr.toLong()
    }

    fun formatMilliUnits(milliUnits: Long): String {
        val whole = milliUnits / SCALE
        val frac = (milliUnits % SCALE).toString().padStart(3, '0')
        return "$whole.$frac"
    }

    fun resolveUnitPriceTzs(product: Product, unit: ProductUnit?, tier: PriceTier): Long {
        return when (tier) {
            PriceTier.RETAIL -> unit?.retailPrice ?: product.retailPrice
            PriceTier.WHOLESALE -> unit?.wholesalePrice ?: product.wholesalePrice
        }
    }

    /**
     * Computes line total in integer TZS for a given quantity string and unit price.
     */
    fun computeLineTotalTzs(quantity: String, unitPriceTzs: Long): Long {
        val milli = parseMilliUnits(quantity)
        return ((milli.toDouble() / SCALE.toDouble()) * unitPriceTzs.toDouble()).roundToLong()
    }

    /**
     * Converts sell-unit quantity into base-unit milli-units using the unit's conversion factor.
     */
    fun toBaseMilliUnits(quantity: String, unit: ProductUnit?): Long {
        val qtyMilli = parseMilliUnits(quantity)
        val factorMilli = unit?.let { parseMilliUnits(it.conversionFactor) } ?: SCALE
        return (qtyMilli * factorMilli) / SCALE
    }
}
