<?php

namespace App\Services;

use App\Models\Device;
use App\Models\Payment;
use App\Models\Product;
use App\Models\Sale;
use App\Models\SaleItem;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Models\User;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class SaleService
{
    public function __construct(
        private readonly StockService $stockService,
        private readonly CreditService $creditService,
        private readonly PharmacyService $pharmacyService,
        private readonly OwnerNotificationService $notificationService,
        private readonly AuditLogger $auditLogger,
        private readonly SyncLogService $syncLogService,
    ) {}

    /**
     * @param  array<string, mixed>  $data
     */
    public function recordSale(
        Shop $shop,
        User $cashier,
        array $data,
        bool $fromOfflineSync = false,
    ): Sale {
        return DB::transaction(function () use ($shop, $cashier, $data, $fromOfflineSync): Sale {
            $saleId = (string) ($data['id'] ?? Str::uuid7());
            $existing = Sale::query()
                ->with(['items', 'payments'])
                ->where('id', $saleId)
                ->where('shop_id', $shop->id)
                ->first();

            if ($existing) {
                return $existing;
            }

            $role = $cashier->roleForShop($shop->id);
            $discountAmount = (int) ($data['discount_amount'] ?? 0);
            if ($discountAmount > 0 && ($role === null || ! $role->canGiveDiscount())) {
                throw new \RuntimeException('User is not authorized to apply a discount.');
            }

            $itemsInput = (array) ($data['items'] ?? []);
            if ($itemsInput === []) {
                throw new \InvalidArgumentException('A sale must contain at least one item.');
            }

            $paymentsInput = (array) ($data['payments'] ?? []);
            if ($paymentsInput === []) {
                throw new \InvalidArgumentException('A sale must contain at least one payment.');
            }

            $creditAmount = 0;
            foreach ($paymentsInput as $p) {
                if (($p['method'] ?? '') === 'credit') {
                    $creditAmount += (int) $p['amount'];
                }
            }
            $customerId = isset($data['customer_id']) && $data['customer_id'] !== '' ? (string) $data['customer_id'] : null;
            if ($creditAmount > 0 && $customerId === null) {
                throw new \InvalidArgumentException('Credit sales must specify a customer_id.');
            }

            $deviceCode = (string) ($data['device_code'] ?? 'POS01');
            $device = Device::query()
                ->where('shop_id', $shop->id)
                ->where('device_code', $deviceCode)
                ->first();

            $subtotal = 0;
            $preparedItems = [];
            $lowStockProducts = [];

            foreach ($itemsInput as $itemInput) {
                $product = Product::query()
                    ->where('id', $itemInput['product_id'])
                    ->where('shop_id', $shop->id)
                    ->firstOrFail();

                if (($product->is_prescription_only || $product->is_controlled) && ($role === null || ! $role->canDispenseRestricted())) {
                    throw new \RuntimeException("Restricted medicine '{$product->name}' requires Pharmacist or Owner authorization.");
                }

                $quantity = (float) $itemInput['quantity'];
                $baseQuantity = (float) ($itemInput['base_quantity'] ?? $quantity);
                if ($quantity <= 0.0 || $baseQuantity <= 0.0) {
                    throw new \InvalidArgumentException('Sale item quantities must be positive.');
                }

                $unitPrice = (int) $itemInput['unit_price'];
                $unitCost = (int) ($itemInput['unit_cost'] ?? $product->cost_price);
                $itemDiscount = (int) ($itemInput['discount_amount'] ?? 0);
                $lineTotal = (int) ($itemInput['line_total'] ?? max(0, (int) round($quantity * $unitPrice) - $itemDiscount));

                $subtotal += $lineTotal;

                $explicitBatchId = isset($itemInput['batch_id']) && $itemInput['batch_id'] !== '' ? (string) $itemInput['batch_id'] : null;

                if ($shop->shop_type === 'pharmacy') {
                    $allocations = $this->pharmacyService->allocateFefo($shop, $product->id, $baseQuantity, $explicitBatchId);
                    $remainingLineTotal = $lineTotal;
                    foreach ($allocations as $index => $alloc) {
                        $isLast = $index === count($allocations) - 1;
                        $ratio = $alloc['quantity'] / $baseQuantity;
                        $allocLineTotal = $isLast ? $remainingLineTotal : (int) round($lineTotal * $ratio);
                        $remainingLineTotal -= $allocLineTotal;
                        $allocSellQty = $quantity * $ratio;

                        $preparedItems[] = [
                            'id' => $index === 0 ? (string) ($itemInput['id'] ?? Str::uuid7()) : (string) Str::uuid7(),
                            'movement_id' => $index === 0 ? (string) ($itemInput['movement_id'] ?? Str::uuid7()) : (string) Str::uuid7(),
                            'product' => $product,
                            'batch_id' => $alloc['batch']->id,
                            'unit_name' => (string) ($itemInput['unit_name'] ?? $product->base_unit),
                            'quantity' => number_format($allocSellQty, 3, '.', ''),
                            'base_quantity' => number_format($alloc['quantity'], 3, '.', ''),
                            'unit_price' => $unitPrice,
                            'unit_cost' => $alloc['batch']->cost_price ?: $unitCost,
                            'discount_amount' => $index === 0 ? $itemDiscount : 0,
                            'line_total' => $allocLineTotal,
                            'patient_name' => $itemInput['patient_name'] ?? null,
                            'prescriber_name' => $itemInput['prescriber_name'] ?? null,
                            'prescription_ref' => $itemInput['prescription_ref'] ?? null,
                            'dispensing_notes' => $itemInput['dispensing_notes'] ?? null,
                        ];
                    }
                } else {
                    $currentLevel = StockLevel::query()
                        ->where('shop_id', $shop->id)
                        ->where('product_id', $product->id)
                        ->whereNull('batch_id')
                        ->lockForUpdate()
                        ->first();

                    $available = $currentLevel ? (float) $currentLevel->quantity : 0.0;
                    $afterSale = $available - $baseQuantity;
                    if ($afterSale < -0.0001 && ! $shop->allow_negative_stock) {
                        if (! $fromOfflineSync) {
                            throw new \RuntimeException("Insufficient stock for {$product->name}. Available: {$available}");
                        }

                        $this->auditLogger->log(
                            shopId: $shop->id,
                            userId: $cashier->id,
                            action: 'offline_stock_shortfall',
                            entityType: 'product',
                            entityId: $product->id,
                            oldValues: ['available' => number_format($available, 3, '.', '')],
                            newValues: ['sold_base_quantity' => number_format($baseQuantity, 3, '.', ''), 'sale_id' => $saleId],
                        );
                    }

                    $preparedItems[] = [
                        'id' => (string) ($itemInput['id'] ?? Str::uuid7()),
                        'movement_id' => (string) ($itemInput['movement_id'] ?? Str::uuid7()),
                        'product' => $product,
                        'batch_id' => $explicitBatchId,
                        'unit_name' => (string) ($itemInput['unit_name'] ?? $product->base_unit),
                        'quantity' => number_format($quantity, 3, '.', ''),
                        'base_quantity' => number_format($baseQuantity, 3, '.', ''),
                        'unit_price' => $unitPrice,
                        'unit_cost' => $unitCost,
                        'discount_amount' => $itemDiscount,
                        'line_total' => $lineTotal,
                        'patient_name' => $itemInput['patient_name'] ?? null,
                        'prescriber_name' => $itemInput['prescriber_name'] ?? null,
                        'prescription_ref' => $itemInput['prescription_ref'] ?? null,
                        'dispensing_notes' => $itemInput['dispensing_notes'] ?? null,
                    ];
                }
            }

            $totalAmount = max(0, $subtotal - $discountAmount);
            $paymentTotal = array_sum(array_map(fn (array $p): int => (int) $p['amount'], $paymentsInput));
            if ($paymentTotal !== $totalAmount) {
                throw new \InvalidArgumentException("Payment total ({$paymentTotal}) must equal sale total ({$totalAmount}).");
            }

            $soldAt = $data['sold_at'] ?? now()->utc();
            $sale = Sale::query()->create([
                'id' => $saleId,
                'shop_id' => $shop->id,
                'device_id' => $device?->id,
                'device_code' => $deviceCode,
                'cashier_id' => $cashier->id,
                'customer_id' => $customerId,
                'receipt_number' => (string) $data['receipt_number'],
                'price_tier' => (string) ($data['price_tier'] ?? 'retail'),
                'subtotal_amount' => $subtotal,
                'discount_amount' => $discountAmount,
                'total_amount' => $totalAmount,
                'status' => 'completed',
                'sold_at' => $soldAt,
                'created_at' => now()->utc(),
            ]);

            foreach ($preparedItems as $item) {
                /** @var Product $product */
                $product = $item['product'];
                $saleItem = SaleItem::query()->create([
                    'id' => $item['id'],
                    'shop_id' => $shop->id,
                    'sale_id' => $sale->id,
                    'product_id' => $product->id,
                    'batch_id' => $item['batch_id'],
                    'unit_name' => $item['unit_name'],
                    'quantity' => $item['quantity'],
                    'base_quantity' => $item['base_quantity'],
                    'unit_price' => $item['unit_price'],
                    'unit_cost' => $item['unit_cost'],
                    'discount_amount' => $item['discount_amount'],
                    'line_total' => $item['line_total'],
                    'created_at' => now()->utc(),
                ]);

                $this->stockService->recordMovement(
                    shopId: $shop->id,
                    productId: $product->id,
                    batchId: $item['batch_id'],
                    movementType: 'sale',
                    quantityDelta: '-'.$item['base_quantity'],
                    userId: $cashier->id,
                    referenceType: 'sale',
                    referenceId: $sale->id,
                    unitCost: $item['unit_cost'],
                    reason: "Sale {$sale->receipt_number}",
                    movementId: $item['movement_id'],
                );

                if ($product->is_prescription_only || $product->is_controlled) {
                    $this->pharmacyService->recordDispensingLog([
                        'shop_id' => $shop->id,
                        'sale_id' => $sale->id,
                        'sale_item_id' => $saleItem->id,
                        'product_id' => $product->id,
                        'batch_id' => $item['batch_id'],
                        'pharmacist_id' => $cashier->id,
                        'quantity' => $item['base_quantity'],
                        'patient_name' => $item['patient_name'],
                        'prescriber_name' => $item['prescriber_name'],
                        'prescription_ref' => $item['prescription_ref'],
                        'notes' => $item['dispensing_notes'],
                        'dispensed_at' => $soldAt,
                    ]);

                    $this->auditLogger->log(
                        shopId: $shop->id,
                        userId: $cashier->id,
                        action: 'restricted_item_dispensed',
                        entityType: 'product',
                        entityId: $product->id,
                        newValues: [
                            'sale_id' => $sale->id,
                            'batch_id' => $item['batch_id'],
                            'quantity' => $item['base_quantity'],
                            'patient_name' => $item['patient_name'],
                        ],
                    );
                }

                if ((float) $product->low_stock_threshold > 0) {
                    $totalRemaining = (float) StockLevel::query()
                        ->where('shop_id', $shop->id)
                        ->where('product_id', $product->id)
                        ->sum('quantity');
                    if ($totalRemaining <= (float) $product->low_stock_threshold) {
                        $lowStockProducts[$product->id] = [
                            'name' => $product->name,
                            'remaining' => number_format($totalRemaining, 3, '.', ''),
                        ];
                    }
                }
            }

            foreach ($paymentsInput as $paymentInput) {
                Payment::query()->create([
                    'id' => (string) ($paymentInput['id'] ?? Str::uuid7()),
                    'shop_id' => $shop->id,
                    'sale_id' => $sale->id,
                    'customer_id' => $customerId,
                    'method' => (string) $paymentInput['method'],
                    'provider' => $paymentInput['provider'] ?? null,
                    'amount' => (int) $paymentInput['amount'],
                    'paid_at' => $paymentInput['paid_at'] ?? $soldAt,
                    'created_at' => now()->utc(),
                ]);
            }

            if ($creditAmount > 0 && $customerId !== null) {
                $this->creditService->recordSaleCharge(
                    shopId: $shop->id,
                    customerId: $customerId,
                    saleId: $sale->id,
                    amount: $creditAmount,
                    userId: $cashier->id,
                    reason: "Credit sale {$sale->receipt_number}",
                    entryId: $data['credit_entry_id'] ?? null,
                    createdAt: is_string($soldAt) ? $soldAt : $soldAt->toIso8601String(),
                );

                $this->notificationService->notifyShopOwners(
                    shop: $shop,
                    type: 'credit_given',
                    title: "{$shop->code}: Credit Sale ({$creditAmount} TZS)",
                    body: "Receipt {$sale->receipt_number} included {$creditAmount} TZS on credit.",
                    payload: ['sale_id' => $sale->id, 'amount' => $creditAmount],
                );
            }

            if ($discountAmount > 0) {
                $this->auditLogger->log(
                    shopId: $shop->id,
                    userId: $cashier->id,
                    action: 'sale_discount_applied',
                    entityType: 'sale',
                    entityId: $sale->id,
                    newValues: [
                        'receipt_number' => $sale->receipt_number,
                        'discount_amount' => $discountAmount,
                        'total_amount' => $totalAmount,
                    ],
                );
            }

            $this->notificationService->notifyShopOwners(
                shop: $shop,
                type: 'large_sale',
                title: "{$shop->code}: Large Sale ({$totalAmount} TZS)",
                body: "Receipt {$sale->receipt_number} completed for {$totalAmount} TZS.",
                payload: ['sale_id' => $sale->id, 'total_amount' => $totalAmount],
                saleAmountForThreshold: $totalAmount,
            );

            foreach ($lowStockProducts as $prodId => $info) {
                $this->notificationService->notifyShopOwners(
                    shop: $shop,
                    type: 'low_stock',
                    title: "{$shop->code}: Low Stock — {$info['name']}",
                    body: "{$info['name']} is down to {$info['remaining']} units.",
                    payload: ['product_id' => $prodId, 'remaining' => $info['remaining']],
                );
            }

            $sale->load(['items', 'payments']);

            $this->syncLogService->recordChange(
                shopId: $shop->id,
                entityType: 'sale',
                entityId: $sale->id,
                action: 'upsert',
                payload: $sale->toArray(),
            );

            return $sale;
        });
    }

    /**
     * Appends reversing sale, payment, credit, and stock movement records without mutating the original sale.
     */
    public function voidSale(
        Sale $originalSale,
        User $actor,
        string $reason,
        ?string $reversalSaleId = null,
        ?string $reversalReceiptNumber = null,
    ): Sale {
        return DB::transaction(function () use ($originalSale, $actor, $reason, $reversalSaleId, $reversalReceiptNumber): Sale {
            $role = $actor->roleForShop($originalSale->shop_id);
            if ($role === null || ! $role->canVoidSale()) {
                throw new \RuntimeException('User is not authorized to void sales.');
            }

            if ($originalSale->status !== 'completed') {
                throw new \InvalidArgumentException('Only completed sales can be voided.');
            }

            $revId = $reversalSaleId ?? (string) Str::uuid7();
            $existingById = Sale::query()
                ->with(['items', 'payments'])
                ->where('id', $revId)
                ->where('shop_id', $originalSale->shop_id)
                ->first();
            if ($existingById) {
                return $existingById;
            }

            $alreadyVoided = Sale::query()
                ->where('shop_id', $originalSale->shop_id)
                ->where('voided_sale_id', $originalSale->id)
                ->exists();
            if ($alreadyVoided) {
                throw new \InvalidArgumentException('This sale has already been voided.');
            }

            $originalSale->load(['items', 'payments']);

            $reversalSale = Sale::query()->create([
                'id' => $revId,
                'shop_id' => $originalSale->shop_id,
                'device_id' => $originalSale->device_id,
                'device_code' => $originalSale->device_code,
                'cashier_id' => $actor->id,
                'customer_id' => $originalSale->customer_id,
                'receipt_number' => $reversalReceiptNumber ?? ($originalSale->receipt_number.'-VOID'),
                'price_tier' => $originalSale->price_tier,
                'subtotal_amount' => -$originalSale->subtotal_amount,
                'discount_amount' => -$originalSale->discount_amount,
                'total_amount' => -$originalSale->total_amount,
                'status' => 'void_reversal',
                'voided_sale_id' => $originalSale->id,
                'void_reason' => $reason,
                'sold_at' => now()->utc(),
                'created_at' => now()->utc(),
            ]);

            foreach ($originalSale->items as $item) {
                $this->stockService->recordMovement(
                    shopId: $originalSale->shop_id,
                    productId: $item->product_id,
                    batchId: $item->batch_id,
                    movementType: 'void',
                    quantityDelta: $item->base_quantity,
                    userId: $actor->id,
                    referenceType: 'sale_void',
                    referenceId: $reversalSale->id,
                    unitCost: $item->unit_cost,
                    reason: "Void {$originalSale->receipt_number}: {$reason}",
                );
            }

            $creditReversed = 0;
            foreach ($originalSale->payments as $payment) {
                Payment::query()->create([
                    'id' => (string) Str::uuid7(),
                    'shop_id' => $originalSale->shop_id,
                    'sale_id' => $reversalSale->id,
                    'customer_id' => $payment->customer_id,
                    'method' => $payment->method,
                    'provider' => $payment->provider,
                    'amount' => -$payment->amount,
                    'paid_at' => now()->utc(),
                    'created_at' => now()->utc(),
                ]);
                if ($payment->method === 'credit') {
                    $creditReversed += (int) $payment->amount;
                }
            }

            if ($creditReversed > 0 && $originalSale->customer_id !== null) {
                $this->creditService->recordVoidAdjustment(
                    shopId: $originalSale->shop_id,
                    customerId: $originalSale->customer_id,
                    reversalSaleId: $reversalSale->id,
                    amountToReverse: $creditReversed,
                    userId: $actor->id,
                    reason: "Void {$originalSale->receipt_number}: {$reason}",
                );
            }

            $this->auditLogger->log(
                shopId: $originalSale->shop_id,
                userId: $actor->id,
                action: 'sale_voided',
                entityType: 'sale',
                entityId: $originalSale->id,
                oldValues: [
                    'receipt_number' => $originalSale->receipt_number,
                    'total_amount' => $originalSale->total_amount,
                ],
                newValues: [
                    'reversal_sale_id' => $reversalSale->id,
                    'void_reason' => $reason,
                ],
            );

            $shop = Shop::query()->find($originalSale->shop_id);
            if ($shop) {
                $this->notificationService->notifyShopOwners(
                    shop: $shop,
                    type: 'sale_voided',
                    title: "{$shop->code}: Sale Voided ({$originalSale->receipt_number})",
                    body: "Voided {$originalSale->total_amount} TZS by {$actor->name}. Reason: {$reason}",
                    payload: ['sale_id' => $originalSale->id, 'reversal_sale_id' => $reversalSale->id],
                );
            }

            $reversalSale->load(['items', 'payments']);

            $this->syncLogService->recordChange(
                shopId: $originalSale->shop_id,
                entityType: 'sale_void',
                entityId: $reversalSale->id,
                action: 'upsert',
                payload: $reversalSale->toArray(),
            );

            return $reversalSale;
        });
    }
}
