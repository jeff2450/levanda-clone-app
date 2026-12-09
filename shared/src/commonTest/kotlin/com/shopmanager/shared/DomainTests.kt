package com.shopmanager.shared

import com.shopmanager.shared.domain.FefoSelector
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.domain.SaleCartEngine
import com.shopmanager.shared.domain.StockBatch
import com.shopmanager.shared.model.CartLineInput
import com.shopmanager.shared.model.PaymentLineInput
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.ProductUnit
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.sync.ReceiptNumberFormatter
import com.shopmanager.shared.util.UuidV7
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DomainTests {
    @Test
    fun calculates_fractional_quantity_and_unit_conversion() {
        val roll = ProductUnit(
            id = "u1",
            unitName = "roll",
            conversionFactor = "100.000",
            retailPrice = 240000L,
            wholesalePrice = 215000L,
        )
        val product = Product(
            id = "p1",
            shopId = 1L,
            name = "Cable 2.5mm",
            sku = "CBL-25",
            baseUnit = "metre",
            costPrice = 1800L,
            retailPrice = 2500L,
            wholesalePrice = 2200L,
            units = listOf(roll),
        )

        val unitPrice = PricingCalculator.resolveUnitPriceTzs(product, null, PriceTier.RETAIL)
        assertEquals(2500L, unitPrice)
        assertEquals(6250L, PricingCalculator.computeLineTotalTzs("2.5", unitPrice))
        assertEquals(250_000L, PricingCalculator.toBaseMilliUnits("2.5", roll))
    }

    @Test
    fun fefo_selects_oldest_unexpired_batch_and_blocks_expired() {
        val today = LocalDate(2026, 12, 9)
        val batches = listOf(
            StockBatch("b-exp", "p1", "EXP-01", LocalDate(2026, 12, 1), 10_000L),
            StockBatch("b-later", "p1", "LAT-02", LocalDate(2027, 6, 1), 10_000L),
            StockBatch("b-soon", "p1", "SOON-03", LocalDate(2027, 1, 15), 4_000L),
        )

        val allocated = FefoSelector.allocate(batches, 6_000L, today)
        assertEquals(2, allocated.size)
        assertEquals("SOON-03", allocated[0].batchNumber)
        assertEquals(4_000L, allocated[0].allocatedMilliUnits)
        assertEquals("LAT-02", allocated[1].batchNumber)
        assertEquals(2_000L, allocated[1].allocatedMilliUnits)

        assertFailsWith<IllegalStateException> {
            FefoSelector.allocate(listOf(batches[0]), 1_000L, today)
        }
    }

    @Test
    fun formats_offline_receipt_number_and_generates_valid_uuidv7() {
        assertEquals("HW01-POS01-000042", ReceiptNumberFormatter.format("hw01", "pos01", 42L))

        val id = UuidV7.generate(1_700_000_000_000L)
        assertEquals(36, id.length)
        assertEquals('7', id[14])
        assertTrue(id[19] in charArrayOf('8', '9', 'a', 'b'))
    }

    @Test
    fun sale_cart_engine_builds_split_payment_sale_and_enforces_rules() {
        val product = Product(
            id = "p1",
            shopId = 1L,
            name = "Cable 2.5mm",
            sku = "CBL-25",
            baseUnit = "metre",
            costPrice = 1800L,
            retailPrice = 2500L,
            wholesalePrice = 2200L,
        )

        val bundle = SaleCartEngine.buildSale(
            shopId = 1L,
            shopCode = "HW01",
            deviceCode = "POS01",
            receiptSequence = 7L,
            cashierId = 2L,
            role = ShopRole.CASHIER,
            priceTier = PriceTier.RETAIL,
            lines = listOf(CartLineInput(product, null, "2.5")),
            discountAmountTzs = 0L,
            payments = listOf(
                PaymentLineInput(PaymentMethod.CASH, null, 5000L),
                PaymentLineInput(PaymentMethod.MOBILE_MONEY, "M-Pesa", 1250L),
            ),
            availableBaseMilliByProduct = mapOf("p1" to 10_000L),
            allowNegativeStock = false,
        )

        assertEquals("HW01-POS01-000007", bundle.sale.receiptNumber)
        assertEquals(6250L, bundle.sale.totalAmount)
        assertEquals(2, bundle.sale.payments.size)
        assertEquals("-2.500", bundle.stockMovements.single().quantityDelta)

        // Cashier cannot apply discounts offline
        assertFailsWith<IllegalArgumentException> {
            SaleCartEngine.buildSale(
                shopId = 1L,
                shopCode = "HW01",
                deviceCode = "POS01",
                receiptSequence = 8L,
                cashierId = 2L,
                role = ShopRole.CASHIER,
                priceTier = PriceTier.RETAIL,
                lines = listOf(CartLineInput(product, null, "1")),
                discountAmountTzs = 500L,
                payments = listOf(PaymentLineInput(PaymentMethod.CASH, null, 2000L)),
                availableBaseMilliByProduct = mapOf("p1" to 10_000L),
                allowNegativeStock = false,
            )
        }

        // Insufficient stock fails when allowNegativeStock = false
        assertFailsWith<IllegalArgumentException> {
            SaleCartEngine.buildSale(
                shopId = 1L,
                shopCode = "HW01",
                deviceCode = "POS01",
                receiptSequence = 8L,
                cashierId = 2L,
                role = ShopRole.MANAGER,
                priceTier = PriceTier.RETAIL,
                lines = listOf(CartLineInput(product, null, "20")),
                discountAmountTzs = 0L,
                payments = listOf(PaymentLineInput(PaymentMethod.CASH, null, 50000L)),
                availableBaseMilliByProduct = mapOf("p1" to 10_000L),
                allowNegativeStock = false,
            )
        }

        // Credit sale requires a customerId and generates a CreditEntry charge
        assertFailsWith<IllegalArgumentException> {
            SaleCartEngine.buildSale(
                shopId = 1L,
                shopCode = "HW01",
                deviceCode = "POS01",
                receiptSequence = 9L,
                cashierId = 2L,
                role = ShopRole.CASHIER,
                priceTier = PriceTier.RETAIL,
                lines = listOf(CartLineInput(product, null, "2")),
                discountAmountTzs = 0L,
                payments = listOf(PaymentLineInput(PaymentMethod.CREDIT, null, 5000L)),
                availableBaseMilliByProduct = mapOf("p1" to 10_000L),
                allowNegativeStock = false,
                customerId = null,
            )
        }

        val creditBundle = SaleCartEngine.buildSale(
            shopId = 1L,
            shopCode = "HW01",
            deviceCode = "POS01",
            receiptSequence = 10L,
            cashierId = 2L,
            role = ShopRole.CASHIER,
            priceTier = PriceTier.RETAIL,
            lines = listOf(CartLineInput(product, null, "2")),
            discountAmountTzs = 0L,
            payments = listOf(
                PaymentLineInput(PaymentMethod.CASH, null, 2000L),
                PaymentLineInput(PaymentMethod.CREDIT, null, 3000L),
            ),
            availableBaseMilliByProduct = mapOf("p1" to 10_000L),
            allowNegativeStock = false,
            customerId = "cust-1",
        )
        assertEquals("cust-1", creditBundle.sale.customerId)
        assertEquals(3000L, creditBundle.creditEntry?.amount)
    }
}
