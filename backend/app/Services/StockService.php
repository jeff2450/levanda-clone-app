<?php

namespace App\Services;

use App\Models\Product;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Models\StockMovement;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class StockService
{
    public function __construct(
        private readonly SyncLogService $syncLogService,
        private readonly AuditLogger $auditLogger,
        private readonly PharmacyService $pharmacyService,
    ) {}

    /**
     * @param  array<string, mixed>  $data
     */
    public function recordStockIn(int $shopId, int $userId, array $data): StockMovement
    {
        return DB::transaction(function () use ($shopId, $userId, $data): StockMovement {
            $movementId = (string) ($data['id'] ?? Str::uuid7());
            $existing = StockMovement::query()
                ->where('id', $movementId)
                ->where('shop_id', $shopId)
                ->first();

            if ($existing) {
                return $existing;
            }

            $shop = Shop::query()->findOrFail($shopId);
            $product = Product::query()
                ->where('id', $data['product_id'])
                ->where('shop_id', $shopId)
                ->firstOrFail();

            $quantityDelta = number_format((float) $data['quantity'], 3, '.', '');
            if ((float) $quantityDelta <= 0.0) {
                throw new \InvalidArgumentException('Stock-in quantity must be greater than zero.');
            }

            $unitCost = isset($data['unit_cost']) ? (int) $data['unit_cost'] : $product->cost_price;
            $batchId = $data['batch_id'] ?? null;

            if ($shop->shop_type === 'pharmacy' || (isset($data['batch_number']) && isset($data['expiry_date']))) {
                if (empty($data['batch_number']) || empty($data['expiry_date'])) {
                    throw new \InvalidArgumentException('Pharmacy stock-in requires batch_number and expiry_date.');
                }
                $batch = $this->pharmacyService->upsertBatch(
                    shopId: $shopId,
                    productId: $product->id,
                    batchNumber: (string) $data['batch_number'],
                    expiryDateYmd: (string) $data['expiry_date'],
                    costPrice: $unitCost,
                    batchId: $batchId,
                );
                $batchId = $batch->id;
            }

            $movement = StockMovement::query()->create([
                'id' => $movementId,
                'shop_id' => $shopId,
                'product_id' => $product->id,
                'batch_id' => $batchId,
                'movement_type' => 'stock_in',
                'quantity_delta' => $quantityDelta,
                'unit_cost' => $unitCost,
                'reason' => $data['reason'] ?? 'Stock-in',
                'supplier_name' => $data['supplier_name'] ?? null,
                'reference_type' => 'stock_in',
                'reference_id' => $movementId,
                'created_by' => $userId,
                'created_at' => $data['created_at'] ?? now()->utc(),
            ]);

            $level = $this->rebuildStockLevel($shopId, $product->id, $movement->batch_id);

            $this->auditLogger->log(
                shopId: $shopId,
                userId: $userId,
                action: 'stock_in_recorded',
                entityType: 'stock_movement',
                entityId: $movement->id,
                newValues: [
                    'product_id' => $product->id,
                    'batch_id' => $batchId,
                    'quantity_delta' => $movement->quantity_delta,
                    'unit_cost' => $movement->unit_cost,
                    'supplier_name' => $movement->supplier_name,
                ],
            );

            $this->syncLogService->recordChange(
                shopId: $shopId,
                entityType: 'stock_level',
                entityId: $level->id,
                action: 'upsert',
                payload: $level->toArray(),
            );

            return $movement;
        });
    }

    public function recordMovement(
        int $shopId,
        string $productId,
        ?string $batchId,
        string $movementType,
        string $quantityDelta,
        int $userId,
        ?string $referenceType = null,
        ?string $referenceId = null,
        ?int $unitCost = null,
        ?string $reason = null,
        ?string $movementId = null,
    ): StockMovement {
        $id = $movementId ?? (string) Str::uuid7();
        $existing = StockMovement::query()
            ->where('id', $id)
            ->where('shop_id', $shopId)
            ->first();

        if ($existing) {
            return $existing;
        }

        $movement = StockMovement::query()->create([
            'id' => $id,
            'shop_id' => $shopId,
            'product_id' => $productId,
            'batch_id' => $batchId,
            'movement_type' => $movementType,
            'quantity_delta' => $quantityDelta,
            'unit_cost' => $unitCost,
            'reason' => $reason,
            'reference_type' => $referenceType,
            'reference_id' => $referenceId,
            'created_by' => $userId,
            'created_at' => now()->utc(),
        ]);

        $level = $this->rebuildStockLevel($shopId, $productId, $batchId);

        $this->syncLogService->recordChange(
            shopId: $shopId,
            entityType: 'stock_level',
            entityId: $level->id,
            action: 'upsert',
            payload: $level->toArray(),
        );

        return $movement;
    }

    public function rebuildStockLevel(int $shopId, string $productId, ?string $batchId = null): StockLevel
    {
        $query = StockLevel::query()
            ->where('shop_id', $shopId)
            ->where('product_id', $productId);

        if ($batchId === null) {
            $query->whereNull('batch_id');
        } else {
            $query->where('batch_id', $batchId);
        }

        $existing = $query->lockForUpdate()->first();

        $sumQuery = StockMovement::query()
            ->where('shop_id', $shopId)
            ->where('product_id', $productId);

        if ($batchId === null) {
            $sumQuery->whereNull('batch_id');
        } else {
            $sumQuery->where('batch_id', $batchId);
        }

        $total = number_format((float) $sumQuery->sum('quantity_delta'), 3, '.', '');

        if ($existing) {
            $existing->quantity = $total;
            $existing->updated_at = now()->utc();
            $existing->save();

            return $existing;
        }

        return StockLevel::query()->create([
            'shop_id' => $shopId,
            'product_id' => $productId,
            'batch_id' => $batchId,
            'quantity' => $total,
            'updated_at' => now()->utc(),
        ]);
    }
}
