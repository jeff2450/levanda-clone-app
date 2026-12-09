<?php

namespace Tests\Feature;

use App\Enums\ShopRole;
use App\Models\AuditLog;
use App\Models\Device;
use App\Models\Payment;
use App\Models\Product;
use App\Models\Sale;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Models\StockMovement;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\TestCase;

class SalesAndStockTest extends TestCase
{
    use RefreshDatabase;

    public function test_stock_in_sale_and_void_maintain_append_only_ledgers_and_stock_levels(): void
    {
        $manager = User::factory()->create();
        $cashier = User::factory()->create();

        $shop = Shop::query()->create([
            'code' => 'HW01',
            'name' => 'Hardware',
            'shop_type' => 'hardware',
            'allow_negative_stock' => false,
        ]);
        $shop->users()->attach($manager->id, ['role' => ShopRole::Manager->value, 'active' => true]);
        $shop->users()->attach($cashier->id, ['role' => ShopRole::Cashier->value, 'active' => true]);

        Device::query()->create([
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'name' => 'Counter 1',
            'platform' => 'desktop',
        ]);

        $product = Product::query()->create([
            'shop_id' => $shop->id,
            'name' => 'PVC Pipe 2in',
            'sku' => 'PVC-2',
            'base_unit' => 'metre',
            'cost_price' => 2000,
            'retail_price' => 3000,
            'wholesale_price' => 2600,
        ]);

        // Cashier cannot stock in
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $shop->id,
                'product_id' => $product->id,
                'quantity' => '10.000',
            ])
            ->assertForbidden();

        // Manager records stock-in of 10.000 metres
        $this->actingAs($manager, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $shop->id,
                'product_id' => $product->id,
                'quantity' => '10.000',
                'unit_cost' => 2000,
                'supplier_name' => 'Dar Pipes Ltd',
            ])
            ->assertCreated();

        $this->assertDatabaseHas(StockLevel::class, [
            'shop_id' => $shop->id,
            'product_id' => $product->id,
            'quantity' => '10.000',
        ]);

        // Cashier completes sale of 2.500 metres (7500 TZS)
        $saleId = (string) Str::uuid7();
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/sales', [
                'id' => $saleId,
                'shop_id' => $shop->id,
                'device_code' => 'POS01',
                'receipt_number' => 'HW01-POS01-000001',
                'price_tier' => 'retail',
                'items' => [
                    [
                        'product_id' => $product->id,
                        'unit_name' => 'metre',
                        'quantity' => '2.500',
                        'base_quantity' => '2.500',
                        'unit_price' => 3000,
                        'unit_cost' => 2000,
                        'line_total' => 7500,
                    ],
                ],
                'payments' => [
                    [
                        'method' => 'cash',
                        'amount' => 7500,
                    ],
                ],
            ])
            ->assertCreated()
            ->assertJsonPath('data.total_amount', 7500);

        $this->assertDatabaseHas(StockLevel::class, [
            'shop_id' => $shop->id,
            'product_id' => $product->id,
            'quantity' => '7.500',
        ]);

        // Cashier cannot void sale
        $this->actingAs($cashier, 'sanctum')
            ->postJson("/api/v1/sales/{$saleId}/void", ['reason' => 'Mistake'])
            ->assertForbidden();

        // Manager voids sale (appends reversing records; original sale stays intact)
        $this->actingAs($manager, 'sanctum')
            ->postJson("/api/v1/sales/{$saleId}/void", ['reason' => 'Customer returned item'])
            ->assertCreated()
            ->assertJsonPath('data.status', 'void_reversal')
            ->assertJsonPath('data.total_amount', -7500);

        // Original sale row was never mutated
        $this->assertDatabaseHas(Sale::class, [
            'id' => $saleId,
            'status' => 'completed',
            'total_amount' => 7500,
        ]);

        // Net payments sum to 0 and stock is restored to 10.000
        $this->assertSame(0, (int) Payment::query()->where('shop_id', $shop->id)->sum('amount'));
        $this->assertDatabaseHas(StockLevel::class, [
            'shop_id' => $shop->id,
            'product_id' => $product->id,
            'quantity' => '10.000',
        ]);
        $this->assertSame(3, StockMovement::query()->where('shop_id', $shop->id)->count());
        $this->assertDatabaseHas(AuditLog::class, [
            'shop_id' => $shop->id,
            'action' => 'sale_voided',
            'entity_id' => $saleId,
        ]);
    }

    public function test_offline_sale_and_stock_in_can_sync_idempotently_via_sync_push(): void
    {
        $owner = User::factory()->create();
        $shop = Shop::query()->create(['code' => 'HW01', 'name' => 'Hardware', 'shop_type' => 'hardware']);
        $shop->users()->attach($owner->id, ['role' => ShopRole::Owner->value, 'active' => true]);
        Device::query()->create([
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'name' => 'Counter 1',
            'platform' => 'desktop',
        ]);

        $product = Product::query()->create([
            'shop_id' => $shop->id,
            'name' => 'Cement 50kg',
            'sku' => 'CEM-50',
            'base_unit' => 'bag',
            'cost_price' => 15000,
            'retail_price' => 18000,
            'wholesale_price' => 17000,
        ]);

        $stockMutId = (string) Str::uuid7();
        $stockMovId = (string) Str::uuid7();
        $saleMutId = (string) Str::uuid7();
        $saleId = (string) Str::uuid7();

        $batch = [
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'mutations' => [
                [
                    'id' => $stockMutId,
                    'entity_type' => 'stock_in',
                    'entity_id' => $stockMovId,
                    'action' => 'upsert',
                    'payload' => [
                        'product_id' => $product->id,
                        'quantity' => '5.000',
                        'unit_cost' => 15000,
                        'supplier_name' => 'Twiga Depot',
                    ],
                ],
                [
                    'id' => $saleMutId,
                    'entity_type' => 'sale',
                    'entity_id' => $saleId,
                    'action' => 'upsert',
                    'payload' => [
                        'receipt_number' => 'HW01-POS01-000001',
                        'price_tier' => 'retail',
                        'items' => [
                            [
                                'product_id' => $product->id,
                                'unit_name' => 'bag',
                                'quantity' => '2.000',
                                'base_quantity' => '2.000',
                                'unit_price' => 18000,
                                'unit_cost' => 15000,
                                'line_total' => 36000,
                            ],
                        ],
                        'payments' => [
                            ['method' => 'cash', 'amount' => 36000],
                        ],
                    ],
                ],
            ],
        ];

        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $batch)
            ->assertOk()
            ->assertJsonCount(2, 'accepted')
            ->assertJsonCount(0, 'rejected');

        // Retry same batch -> duplicates
        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $batch)
            ->assertOk()
            ->assertJsonCount(0, 'accepted')
            ->assertJsonCount(2, 'duplicates');

        $this->assertDatabaseHas(StockLevel::class, [
            'shop_id' => $shop->id,
            'product_id' => $product->id,
            'quantity' => '3.000',
        ]);
    }
}
