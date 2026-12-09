<?php

namespace App\Services;

use App\Models\Product;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Models\Stocktake;
use App\Models\StocktakeItem;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class StocktakeService
{
    public function __construct(
        private readonly StockService $stockService,
        private readonly AuditLogger $auditLogger,
        private readonly OwnerNotificationService $notificationService,
    ) {}

    /**
     * @param  array<int, array{product_id: string, batch_id?: ?string, counted_quantity: numeric-string|float|int}>  $items
     */
    public function recordStocktake(int $shopId, int $userId, array $items, ?string $note = null): Stocktake
    {
        return DB::transaction(function () use ($shopId, $userId, $items, $note): Stocktake {
            $stocktake = Stocktake::query()->create([
                'id' => (string) Str::uuid7(),
                'shop_id' => $shopId,
                'created_by' => $userId,
                'note' => $note,
                'counted_at' => now()->utc(),
                'created_at' => now()->utc(),
            ]);

            foreach ($items as $item) {
                $product = Product::query()
                    ->where('id', $item['product_id'])
                    ->where('shop_id', $shopId)
                    ->firstOrFail();

                $batchId = $item['batch_id'] ?? null;
                $levelQuery = StockLevel::query()
                    ->where('shop_id', $shopId)
                    ->where('product_id', $product->id);
                if ($batchId === null) {
                    $levelQuery->whereNull('batch_id');
                } else {
                    $levelQuery->where('batch_id', $batchId);
                }

                $expected = (float) ($levelQuery->lockForUpdate()->first()?->quantity ?? 0);
                $counted = (float) $item['counted_quantity'];
                $variance = $counted - $expected;

                StocktakeItem::query()->create([
                    'id' => (string) Str::uuid7(),
                    'shop_id' => $shopId,
                    'stocktake_id' => $stocktake->id,
                    'product_id' => $product->id,
                    'batch_id' => $batchId,
                    'expected_quantity' => number_format($expected, 3, '.', ''),
                    'counted_quantity' => number_format($counted, 3, '.', ''),
                    'variance_quantity' => number_format($variance, 3, '.', ''),
                    'created_at' => now()->utc(),
                ]);

                if (abs($variance) > 0.0001) {
                    $this->stockService->recordMovement(
                        shopId: $shopId,
                        productId: $product->id,
                        batchId: $batchId,
                        movementType: 'adjustment',
                        quantityDelta: number_format($variance, 3, '.', ''),
                        userId: $userId,
                        referenceType: 'stocktake',
                        referenceId: $stocktake->id,
                        unitCost: $product->cost_price,
                        reason: $note ?? 'Stocktake variance',
                    );

                    $this->auditLogger->log(
                        shopId: $shopId,
                        userId: $userId,
                        action: 'stock_adjustment_recorded',
                        entityType: 'product',
                        entityId: $product->id,
                        oldValues: ['expected' => number_format($expected, 3, '.', '')],
                        newValues: ['counted' => number_format($counted, 3, '.', ''), 'variance' => number_format($variance, 3, '.', '')],
                    );

                    $shop = Shop::query()->find($shopId);
                    if ($shop) {
                        $this->notificationService->notifyShopOwners(
                            shop: $shop,
                            type: 'stock_adjustment',
                            title: "{$shop->code}: Stock Adjustment — {$product->name}",
                            body: 'Variance: '.number_format($variance, 3, '.', '')." {$product->base_unit}",
                            payload: ['product_id' => $product->id, 'variance' => number_format($variance, 3, '.', '')],
                        );
                    }
                }
            }

            return $stocktake->load('items');
        });
    }
}
