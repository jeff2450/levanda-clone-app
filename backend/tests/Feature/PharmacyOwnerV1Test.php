<?php

namespace Tests\Feature;

use App\Enums\ShopRole;
use App\Jobs\SendOwnerNotificationJob;
use App\Models\AuditLog;
use App\Models\Batch;
use App\Models\DailySummary;
use App\Models\Device;
use App\Models\DispensingLog;
use App\Models\OwnerNotification;
use App\Models\Product;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Models\User;
use Carbon\CarbonImmutable;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Queue;
use Illuminate\Support\Str;
use Tests\TestCase;

class PharmacyOwnerV1Test extends TestCase
{
    use RefreshDatabase;

    public function test_pharmacy_fefo_blocks_expired_batches_and_logs_restricted_dispensing(): void
    {
        $pharmacist = User::factory()->create(['name' => 'Dr. Neema']);
        $cashier = User::factory()->create(['name' => 'Cashier Bob']);

        $pharmacy = Shop::query()->create([
            'code' => 'PH01',
            'name' => 'Main Pharmacy',
            'shop_type' => 'pharmacy',
            'timezone' => 'Africa/Dar_es_Salaam',
        ]);
        $pharmacy->users()->attach($pharmacist->id, ['role' => ShopRole::Pharmacist->value, 'active' => true]);
        $pharmacy->users()->attach($cashier->id, ['role' => ShopRole::Cashier->value, 'active' => true]);

        Device::query()->create([
            'shop_id' => $pharmacy->id,
            'device_code' => 'POS01',
            'name' => 'Pharmacy POS',
            'platform' => 'desktop',
        ]);

        $amox = Product::query()->create([
            'shop_id' => $pharmacy->id,
            'name' => 'Amoxicillin 500mg',
            'sku' => 'AMOX-500',
            'base_unit' => 'capsule',
            'cost_price' => 200,
            'retail_price' => 350,
            'wholesale_price' => 300,
            'is_prescription_only' => true,
        ]);

        $today = CarbonImmutable::now('Africa/Dar_es_Salaam');
        $expiredDate = $today->subDays(5)->format('Y-m-d');
        $soonDate = $today->addDays(20)->format('Y-m-d');
        $laterDate = $today->addDays(120)->format('Y-m-d');

        // Pharmacy stock-in without batch fails validation/service
        $this->actingAs($pharmacist, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $pharmacy->id,
                'product_id' => $amox->id,
                'quantity' => '10.000',
            ])
            ->assertStatus(500);

        // Stock in 3 batches: expired (10), soon (4), later (10)
        $this->actingAs($pharmacist, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $pharmacy->id,
                'product_id' => $amox->id,
                'batch_number' => 'B-EXP',
                'expiry_date' => $expiredDate,
                'quantity' => '10.000',
            ])->assertCreated();

        $this->actingAs($pharmacist, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $pharmacy->id,
                'product_id' => $amox->id,
                'batch_number' => 'B-SOON',
                'expiry_date' => $soonDate,
                'quantity' => '4.000',
            ])->assertCreated();

        $this->actingAs($pharmacist, 'sanctum')
            ->postJson('/api/v1/stock-in', [
                'shop_id' => $pharmacy->id,
                'product_id' => $amox->id,
                'batch_number' => 'B-LATER',
                'expiry_date' => $laterDate,
                'quantity' => '10.000',
            ])->assertCreated();

        // Cashier cannot dispense prescription-only medicine
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/sales', [
                'shop_id' => $pharmacy->id,
                'device_code' => 'POS01',
                'receipt_number' => 'PH01-POS01-000001',
                'price_tier' => 'retail',
                'items' => [[
                    'product_id' => $amox->id,
                    'unit_name' => 'capsule',
                    'quantity' => '6.000',
                    'base_quantity' => '6.000',
                    'unit_price' => 350,
                    'line_total' => 2100,
                ]],
                'payments' => [['method' => 'cash', 'amount' => 2100]],
            ])
            ->assertStatus(500);

        // Pharmacist sells 6 capsules -> FEFO takes 4 from B-SOON and 2 from B-LATER, skips B-EXP
        $this->actingAs($pharmacist, 'sanctum')
            ->postJson('/api/v1/sales', [
                'id' => (string) Str::uuid7(),
                'shop_id' => $pharmacy->id,
                'device_code' => 'POS01',
                'receipt_number' => 'PH01-POS01-000002',
                'price_tier' => 'retail',
                'items' => [[
                    'product_id' => $amox->id,
                    'unit_name' => 'capsule',
                    'quantity' => '6.000',
                    'base_quantity' => '6.000',
                    'unit_price' => 350,
                    'line_total' => 2100,
                    'patient_name' => 'Asha Hassan',
                    'prescriber_name' => 'Dr. Musa',
                ]],
                'payments' => [['method' => 'cash', 'amount' => 2100]],
            ])
            ->assertCreated();

        $expiredBatch = Batch::query()->where('batch_number', 'B-EXP')->firstOrFail();
        $soonBatch = Batch::query()->where('batch_number', 'B-SOON')->firstOrFail();
        $laterBatch = Batch::query()->where('batch_number', 'B-LATER')->firstOrFail();

        // Expired batch untouched (10.000), B-SOON depleted (0.000), B-LATER = 8.000
        $this->assertDatabaseHas(StockLevel::class, ['batch_id' => $expiredBatch->id, 'quantity' => '10.000']);
        $this->assertDatabaseHas(StockLevel::class, ['batch_id' => $soonBatch->id, 'quantity' => '0.000']);
        $this->assertDatabaseHas(StockLevel::class, ['batch_id' => $laterBatch->id, 'quantity' => '8.000']);

        $this->assertSame(2, DispensingLog::query()->where('shop_id', $pharmacy->id)->count());
        $this->assertDatabaseHas(AuditLog::class, [
            'shop_id' => $pharmacy->id,
            'action' => 'restricted_item_dispensed',
            'entity_id' => $amox->id,
        ]);

        // Expiring batches endpoint returns B-EXP and not B-LATER for 30-day window
        $this->actingAs($pharmacist, 'sanctum')
            ->getJson("/api/v1/pharmacy/expiring?shop_id={$pharmacy->id}&days=30")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.batch_number', 'B-EXP');
    }

    public function test_owner_dashboard_notifications_stocktake_csv_and_backup(): void
    {
        Queue::fake();

        $owner = User::factory()->create(['name' => 'Boss']);
        $manager = User::factory()->create(['name' => 'Manager']);

        $shop = Shop::query()->create([
            'code' => 'HW01',
            'name' => 'Hardware',
            'shop_type' => 'hardware',
            'timezone' => 'Africa/Dar_es_Salaam',
        ]);
        $shop->users()->attach($owner->id, ['role' => ShopRole::Owner->value, 'active' => true]);
        $shop->users()->attach($manager->id, ['role' => ShopRole::Manager->value, 'active' => true]);

        $product = Product::query()->create([
            'shop_id' => $shop->id,
            'name' => 'Hammer',
            'sku' => 'HMR-1',
            'base_unit' => 'piece',
            'cost_price' => 5000,
            'retail_price' => 8000,
            'wholesale_price' => 7000,
            'low_stock_threshold' => '5.000',
        ]);

        // Non-owner forbidden from owner dashboard
        $this->actingAs($manager, 'sanctum')
            ->getJson('/api/v1/owner/dashboard')
            ->assertForbidden();

        // Owner registers FCM device token & updates notification settings
        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/owner/device-tokens', ['token' => 'fcm-token-123', 'device_name' => 'Pixel'])
            ->assertCreated();

        $this->actingAs($owner, 'sanctum')
            ->putJson('/api/v1/owner/notification-settings', [
                'large_sale_enabled' => true,
                'large_sale_threshold' => 10000,
            ])
            ->assertOk()
            ->assertJsonPath('data.large_sale_enabled', true);

        // Manager records stocktake setting Hammer count to 12.000 (variance +12) -> queues notification
        $this->actingAs($manager, 'sanctum')
            ->postJson('/api/v1/stocktakes', [
                'shop_id' => $shop->id,
                'note' => 'Initial count',
                'items' => [
                    ['product_id' => $product->id, 'counted_quantity' => '12.000'],
                ],
            ])
            ->assertCreated();

        $this->assertDatabaseHas(StockLevel::class, [
            'shop_id' => $shop->id,
            'product_id' => $product->id,
            'quantity' => '12.000',
        ]);

        // Run daily summary command -> creates daily_summaries & queues SendOwnerNotificationJob
        $this->artisan('shops:send-daily-summaries')->assertExitCode(0);
        $this->assertDatabaseHas(DailySummary::class, ['shop_id' => $shop->id]);

        Queue::assertPushed(SendOwnerNotificationJob::class);

        $notification = OwnerNotification::query()
            ->where('user_id', $owner->id)
            ->where('type', 'daily_summary')
            ->firstOrFail();

        $this->actingAs($owner, 'sanctum')
            ->getJson('/api/v1/owner/notifications')
            ->assertOk();

        $this->actingAs($owner, 'sanctum')
            ->postJson("/api/v1/owner/notifications/{$notification->id}/read")
            ->assertOk();

        $this->actingAs($owner, 'sanctum')
            ->getJson('/api/v1/owner/dashboard')
            ->assertOk()
            ->assertJsonPath('shops.0.shop_code', 'HW01');

        $this->actingAs($manager, 'sanctum')
            ->getJson("/api/v1/audit-logs?shop_id={$shop->id}")
            ->assertOk();

        $this->actingAs($manager, 'sanctum')
            ->get("/api/v1/reports/export/csv?shop_id={$shop->id}")
            ->assertOk()
            ->assertHeader('Content-Type', 'text/csv; charset=UTF-8');

        $this->artisan('shop:backup')->assertExitCode(0);
    }
}
