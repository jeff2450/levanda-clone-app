<?php

namespace Tests\Feature;

use App\Enums\ShopRole;
use App\Models\AuditLog;
use App\Models\Device;
use App\Models\Product;
use App\Models\Shop;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\TestCase;

class ApiV1Test extends TestCase
{
    use RefreshDatabase;

    public function test_user_can_login_with_email_or_phone_and_fetch_profile(): void
    {
        $user = User::factory()->create([
            'email' => 'cashier@example.com',
            'phone' => '+255711111111',
            'password' => 'secret123',
        ]);

        $shop = Shop::query()->create([
            'code' => 'HW01',
            'name' => 'Hardware Shop',
            'shop_type' => 'hardware',
        ]);
        $shop->users()->attach($user->id, ['role' => ShopRole::Cashier->value, 'active' => true]);

        Device::query()->create([
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'name' => 'Counter 1',
            'platform' => 'desktop',
        ]);

        $response = $this->postJson('/api/v1/auth/login', [
            'login' => '+255711111111',
            'password' => 'secret123',
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
        ]);

        $response->assertOk()
            ->assertJsonStructure(['token', 'user' => ['id', 'name', 'shops'], 'device' => ['id', 'device_code']]);

        $token = $response->json('token');

        $this->withToken($token)
            ->getJson('/api/v1/auth/me')
            ->assertOk()
            ->assertJsonPath('data.email', 'cashier@example.com');
    }

    public function test_shop_scoping_and_role_authorization_are_enforced(): void
    {
        $cashier = User::factory()->create();
        $manager = User::factory()->create();

        $shopA = Shop::query()->create(['code' => 'HW01', 'name' => 'Shop A', 'shop_type' => 'hardware']);
        $shopB = Shop::query()->create(['code' => 'PH01', 'name' => 'Shop B', 'shop_type' => 'pharmacy']);

        $shopA->users()->attach($cashier->id, ['role' => ShopRole::Cashier->value, 'active' => true]);
        $shopA->users()->attach($manager->id, ['role' => ShopRole::Manager->value, 'active' => true]);

        // Cashier cannot create product in Shop A
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/products', [
                'shop_id' => $shopA->id,
                'name' => 'PVC Pipe',
                'sku' => 'PVC-1',
                'base_unit' => 'piece',
                'cost_price' => 3000,
                'retail_price' => 4500,
                'wholesale_price' => 4000,
            ])
            ->assertForbidden();

        // Manager cannot access Shop B
        $this->actingAs($manager, 'sanctum')
            ->getJson('/api/v1/products?shop_id='.$shopB->id)
            ->assertForbidden();

        // Manager can create product with units in Shop A
        $createRes = $this->actingAs($manager, 'sanctum')
            ->postJson('/api/v1/products', [
                'shop_id' => $shopA->id,
                'name' => 'Electrical Cable',
                'sku' => 'CBL-25',
                'base_unit' => 'metre',
                'cost_price' => 1500,
                'retail_price' => 2500,
                'wholesale_price' => 2100,
                'units' => [
                    [
                        'unit_name' => 'roll',
                        'conversion_factor' => '100.000',
                        'retail_price' => 240000,
                        'wholesale_price' => 205000,
                        'is_default_sell_unit' => false,
                    ],
                ],
            ]);

        $createRes->assertCreated()
            ->assertJsonPath('data.sku', 'CBL-25')
            ->assertJsonPath('data.units.0.unit_name', 'roll');

        $productId = $createRes->json('data.id');

        // Updating price writes audit_logs
        $this->actingAs($manager, 'sanctum')
            ->patchJson('/api/v1/products/'.$productId, [
                'retail_price' => 2700,
            ])
            ->assertOk()
            ->assertJsonPath('data.retail_price', 2700);

        $this->assertDatabaseHas(AuditLog::class, [
            'shop_id' => $shopA->id,
            'entity_type' => 'product',
            'entity_id' => $productId,
            'action' => 'product_price_or_policy_updated',
        ]);
    }

    public function test_sync_push_is_idempotent_and_pull_returns_changes_by_cursor(): void
    {
        $owner = User::factory()->create();
        $shop = Shop::query()->create(['code' => 'HW01', 'name' => 'Shop A', 'shop_type' => 'hardware']);
        $shop->users()->attach($owner->id, ['role' => ShopRole::Owner->value, 'active' => true]);
        Device::query()->create([
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'name' => 'POS 1',
            'platform' => 'desktop',
        ]);

        $mutationId = (string) Str::uuid7();
        $productId = (string) Str::uuid7();

        $payload = [
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'mutations' => [
                [
                    'id' => $mutationId,
                    'entity_type' => 'product',
                    'entity_id' => $productId,
                    'action' => 'upsert',
                    'payload' => [
                        'name' => 'Portland Cement 50kg',
                        'sku' => 'CEM-50',
                        'base_unit' => 'bag',
                        'cost_price' => 15000,
                        'retail_price' => 17500,
                        'wholesale_price' => 16800,
                    ],
                ],
            ],
        ];

        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $payload)
            ->assertOk()
            ->assertJsonPath('accepted.0', $mutationId)
            ->assertJsonCount(0, 'duplicates')
            ->assertJsonCount(0, 'rejected');

        // Duplicate push is idempotent
        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $payload)
            ->assertOk()
            ->assertJsonCount(0, 'accepted')
            ->assertJsonPath('duplicates.0', $mutationId);

        $this->assertDatabaseHas(Product::class, [
            'id' => $productId,
            'shop_id' => $shop->id,
            'sku' => 'CEM-50',
        ]);

        $pull = $this->actingAs($owner, 'sanctum')
            ->getJson('/api/v1/sync/pull?shop_id='.$shop->id.'&cursor=0&device_code=POS01')
            ->assertOk()
            ->assertJsonPath('has_more', false)
            ->assertJsonPath('changes.0.entity_id', $productId);

        $nextCursor = $pull->json('cursor');
        $this->assertGreaterThan(0, $nextCursor);

        // Pulling with latest cursor returns empty
        $this->actingAs($owner, 'sanctum')
            ->getJson('/api/v1/sync/pull?shop_id='.$shop->id.'&cursor='.$nextCursor)
            ->assertOk()
            ->assertJsonCount(0, 'changes');
    }
}
