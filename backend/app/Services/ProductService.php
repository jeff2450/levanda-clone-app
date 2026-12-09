<?php

namespace App\Services;

use App\Models\Product;
use App\Models\ProductUnit;
use App\Models\Shop;
use Illuminate\Support\Facades\DB;

class ProductService
{
    public function __construct(
        private readonly AuditLogger $auditLogger,
        private readonly SyncLogService $syncLogService,
        private readonly OwnerNotificationService $notificationService,
    ) {}

    /**
     * @param  array<string, mixed>  $data
     */
    public function create(int $shopId, int $userId, array $data): Product
    {
        return DB::transaction(function () use ($shopId, $userId, $data): Product {
            $units = $data['units'] ?? [];
            unset($data['units']);

            $product = Product::query()->create([
                ...$data,
                'shop_id' => $shopId,
            ]);

            $this->syncUnits($product, $units);
            $product->load('units');

            $this->auditLogger->log(
                shopId: $shopId,
                userId: $userId,
                action: 'product_created',
                entityType: 'product',
                entityId: $product->id,
                newValues: $product->toArray(),
            );

            $this->syncLogService->recordChange(
                shopId: $shopId,
                entityType: 'product',
                entityId: $product->id,
                action: 'upsert',
                payload: $product->toArray(),
            );

            return $product;
        });
    }

    /**
     * @param  array<string, mixed>  $data
     */
    public function update(Product $product, int $userId, array $data): Product
    {
        return DB::transaction(function () use ($product, $userId, $data): Product {
            $oldValues = $product->only([
                'cost_price',
                'retail_price',
                'wholesale_price',
                'active',
                'is_prescription_only',
                'is_controlled',
            ]);

            $units = $data['units'] ?? null;
            unset($data['units']);

            $product->fill($data);
            $product->save();

            if (is_array($units)) {
                $this->syncUnits($product, $units);
            }

            $product->load('units');

            $newValues = $product->only(array_keys($oldValues));
            if ($oldValues !== $newValues) {
                $action = $oldValues['active'] !== $newValues['active']
                    ? ($newValues['active'] ? 'product_activated' : 'product_deactivated')
                    : 'product_price_or_policy_updated';

                $this->auditLogger->log(
                    shopId: $product->shop_id,
                    userId: $userId,
                    action: $action,
                    entityType: 'product',
                    entityId: $product->id,
                    oldValues: $oldValues,
                    newValues: $newValues,
                );

                if (
                    $oldValues['retail_price'] !== $newValues['retail_price'] ||
                    $oldValues['wholesale_price'] !== $newValues['wholesale_price']
                ) {
                    $shop = Shop::query()->find($product->shop_id);
                    if ($shop) {
                        $this->notificationService->notifyShopOwners(
                            shop: $shop,
                            type: 'price_change',
                            title: "{$shop->code}: Price Updated — {$product->name}",
                            body: "Retail: {$oldValues['retail_price']} -> {$newValues['retail_price']} TZS",
                            payload: ['product_id' => $product->id],
                        );
                    }
                }
            }

            $this->syncLogService->recordChange(
                shopId: $product->shop_id,
                entityType: 'product',
                entityId: $product->id,
                action: $product->active ? 'upsert' : 'deactivate',
                payload: $product->toArray(),
            );

            return $product;
        });
    }

    /**
     * @param  array<int, array<string, mixed>>  $units
     */
    private function syncUnits(Product $product, array $units): void
    {
        if ($units === []) {
            return;
        }

        $keptUnitNames = [];
        foreach ($units as $unitData) {
            $keptUnitNames[] = $unitData['unit_name'];
            ProductUnit::query()->updateOrCreate(
                [
                    'product_id' => $product->id,
                    'unit_name' => $unitData['unit_name'],
                ],
                [
                    'shop_id' => $product->shop_id,
                    'conversion_factor' => $unitData['conversion_factor'],
                    'retail_price' => $unitData['retail_price'] ?? null,
                    'wholesale_price' => $unitData['wholesale_price'] ?? null,
                    'is_default_sell_unit' => (bool) ($unitData['is_default_sell_unit'] ?? false),
                ],
            );
        }

        $product->units()->whereNotIn('unit_name', $keptUnitNames)->delete();
    }
}
