<?php

namespace App\Services;

use App\Enums\ShopRole;
use App\Models\Category;
use App\Models\Device;
use App\Models\Product;
use App\Models\Sale;
use App\Models\Shop;
use App\Models\SyncProcessedMutation;
use App\Models\User;
use Illuminate\Support\Facades\DB;
use Throwable;

class SyncPushService
{
    public function __construct(
        private readonly ProductService $productService,
        private readonly StockService $stockService,
        private readonly SaleService $saleService,
        private readonly CreditService $creditService,
        private readonly ExpenseService $expenseService,
        private readonly SyncLogService $syncLogService,
    ) {}

    /**
     * @param  array<int, array<string, mixed>>  $mutations
     * @return array{accepted: array<int, string>, duplicates: array<int, string>, rejected: array<int, array{id: string, reason: string}>}
     */
    public function processBatch(int $shopId, string $deviceCode, User $user, array $mutations): array
    {
        $role = $user->roleForShop($shopId);
        $accepted = [];
        $duplicates = [];
        $rejected = [];

        Device::query()
            ->where('shop_id', $shopId)
            ->where('device_code', $deviceCode)
            ->update(['last_sync_at' => now()->utc()]);

        foreach ($mutations as $mutation) {
            $mutationId = (string) $mutation['id'];
            $entityType = (string) $mutation['entity_type'];
            $entityId = (string) $mutation['entity_id'];
            $payload = (array) ($mutation['payload'] ?? []);

            if (SyncProcessedMutation::query()->where('mutation_id', $mutationId)->exists()) {
                $duplicates[] = $mutationId;

                continue;
            }

            try {
                DB::transaction(function () use ($shopId, $deviceCode, $user, $role, $mutationId, $entityType, $entityId, $payload): void {
                    $this->applyMutation($shopId, $deviceCode, $user, $role, $entityType, $entityId, $payload);

                    SyncProcessedMutation::query()->create([
                        'mutation_id' => $mutationId,
                        'shop_id' => $shopId,
                        'device_code' => $deviceCode,
                        'entity_type' => $entityType,
                        'entity_id' => $entityId,
                        'status' => 'accepted',
                        'processed_at' => now()->utc(),
                    ]);
                });

                $accepted[] = $mutationId;
            } catch (Throwable $e) {
                $rejected[] = [
                    'id' => $mutationId,
                    'reason' => $e->getMessage(),
                ];
            }
        }

        return [
            'accepted' => $accepted,
            'duplicates' => $duplicates,
            'rejected' => $rejected,
        ];
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function applyMutation(
        int $shopId,
        string $deviceCode,
        User $user,
        ?ShopRole $role,
        string $entityType,
        string $entityId,
        array $payload,
    ): void {
        if ($role === null) {
            throw new \RuntimeException('User does not have access to this shop.');
        }

        match ($entityType) {
            'category' => $this->upsertCategory($shopId, $role, $entityId, $payload),
            'product' => $this->upsertProduct($shopId, $role, $user->id, $entityId, $payload),
            'stock_in' => $this->recordStockIn($shopId, $role, $user->id, $entityId, $payload),
            'sale' => $this->recordSale($shopId, $deviceCode, $user, $entityId, $payload),
            'sale_void' => $this->voidSale($shopId, $user, $entityId, $payload),
            'customer' => $this->upsertCustomer($shopId, $entityId, $payload),
            'credit_payment' => $this->recordCreditPayment($shopId, $user->id, $entityId, $payload),
            'expense' => $this->recordExpense($shopId, $role, $user->id, $entityId, $payload),
            default => throw new \InvalidArgumentException("Unsupported sync entity_type '{$entityType}'."),
        };
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function upsertCategory(int $shopId, ShopRole $role, string $entityId, array $payload): void
    {
        if (! $role->canManageCatalog()) {
            throw new \RuntimeException('User is not authorized to mutate categories for this shop.');
        }

        $category = Category::query()->updateOrCreate(
            ['id' => $entityId, 'shop_id' => $shopId],
            [
                'name' => (string) ($payload['name'] ?? ''),
                'active' => (bool) ($payload['active'] ?? true),
            ],
        );

        $this->syncLogService->recordChange(
            shopId: $shopId,
            entityType: 'category',
            entityId: $category->id,
            action: $category->active ? 'upsert' : 'deactivate',
            payload: $category->toArray(),
        );
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function upsertProduct(int $shopId, ShopRole $role, int $userId, string $entityId, array $payload): void
    {
        if (! $role->canManageCatalog()) {
            throw new \RuntimeException('User is not authorized to mutate products for this shop.');
        }

        $existing = Product::query()
            ->where('id', $entityId)
            ->where('shop_id', $shopId)
            ->first();

        $attributes = [
            'id' => $entityId,
            'category_id' => $payload['category_id'] ?? null,
            'name' => (string) ($payload['name'] ?? ''),
            'sku' => (string) ($payload['sku'] ?? ''),
            'barcode' => $payload['barcode'] ?? null,
            'base_unit' => (string) ($payload['base_unit'] ?? 'pcs'),
            'cost_price' => (int) ($payload['cost_price'] ?? 0),
            'retail_price' => (int) ($payload['retail_price'] ?? 0),
            'wholesale_price' => (int) ($payload['wholesale_price'] ?? 0),
            'low_stock_threshold' => $payload['low_stock_threshold'] ?? '0.000',
            'is_prescription_only' => (bool) ($payload['is_prescription_only'] ?? false),
            'is_controlled' => (bool) ($payload['is_controlled'] ?? false),
            'active' => (bool) ($payload['active'] ?? true),
            'units' => $payload['units'] ?? [],
        ];

        if ($existing) {
            unset($attributes['id']);
            $this->productService->update($existing, $userId, $attributes);
        } else {
            $this->productService->create($shopId, $userId, $attributes);
        }
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function recordStockIn(int $shopId, ShopRole $role, int $userId, string $entityId, array $payload): void
    {
        if (! $role->canManageStock()) {
            throw new \RuntimeException('User is not authorized to record stock-in for this shop.');
        }

        $this->stockService->recordStockIn($shopId, $userId, [
            ...$payload,
            'id' => $entityId,
        ]);
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function recordSale(int $shopId, string $deviceCode, User $user, string $entityId, array $payload): void
    {
        $shop = Shop::query()->findOrFail($shopId);
        $this->saleService->recordSale(
            shop: $shop,
            cashier: $user,
            data: [
                ...$payload,
                'id' => $entityId,
                'device_code' => $payload['device_code'] ?? $deviceCode,
            ],
            fromOfflineSync: true,
        );
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function voidSale(int $shopId, User $user, string $entityId, array $payload): void
    {
        $originalSale = Sale::query()
            ->where('id', (string) ($payload['voided_sale_id'] ?? ''))
            ->where('shop_id', $shopId)
            ->firstOrFail();

        $this->saleService->voidSale(
            originalSale: $originalSale,
            actor: $user,
            reason: (string) ($payload['void_reason'] ?? 'Voided offline'),
            reversalSaleId: $entityId,
            reversalReceiptNumber: $payload['receipt_number'] ?? null,
        );
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function upsertCustomer(int $shopId, string $entityId, array $payload): void
    {
        $this->creditService->createOrUpdateCustomer($shopId, [
            ...$payload,
            'id' => $entityId,
        ]);
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function recordCreditPayment(int $shopId, int $userId, string $entityId, array $payload): void
    {
        $customerId = (string) ($payload['customer_id'] ?? '');
        $this->creditService->recordCreditPayment($shopId, $customerId, $userId, [
            ...$payload,
            'id' => $entityId,
        ]);
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    private function recordExpense(int $shopId, ShopRole $role, int $userId, string $entityId, array $payload): void
    {
        if (! $role->canRecordExpense()) {
            throw new \RuntimeException('User is not authorized to record expenses for this shop.');
        }

        $this->expenseService->recordExpense($shopId, $userId, [
            ...$payload,
            'id' => $entityId,
        ]);
    }
}
