<?php

namespace Tests\Feature;

use App\Enums\ShopRole;
use App\Models\AuditLog;
use App\Models\CreditEntry;
use App\Models\Customer;
use App\Models\Device;
use App\Models\Expense;
use App\Models\Product;
use App\Models\Shop;
use App\Models\User;
use App\Services\StockService;
use Carbon\CarbonImmutable;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\TestCase;

class CreditExpenseReportTest extends TestCase
{
    use RefreshDatabase;

    public function test_credit_sales_payments_voids_expenses_and_daily_report(): void
    {
        $manager = User::factory()->create(['name' => 'Manager Juma']);
        $cashier = User::factory()->create(['name' => 'Cashier Asha']);

        $shop = Shop::query()->create([
            'code' => 'HW01',
            'name' => 'Hardware',
            'shop_type' => 'hardware',
            'timezone' => 'Africa/Dar_es_Salaam',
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
            'name' => 'Cement 50kg',
            'sku' => 'CEM-50',
            'base_unit' => 'bag',
            'cost_price' => 15000,
            'retail_price' => 18000,
            'wholesale_price' => 17000,
        ]);

        app(StockService::class)->recordStockIn($shop->id, $manager->id, [
            'product_id' => $product->id,
            'quantity' => '20.000',
            'unit_cost' => 15000,
        ]);

        // Create customer
        $custRes = $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/customers', [
                'shop_id' => $shop->id,
                'name' => 'BuildCo Contractors',
                'phone' => '+255712345678',
            ])
            ->assertCreated();
        $customerId = $custRes->json('data.id');

        $todayDar = CarbonImmutable::now('Africa/Dar_es_Salaam')->format('Y-m-d');
        $nowUtc = CarbonImmutable::now('UTC')->toIso8601String();

        // Credit sale without customer_id is rejected
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/sales', [
                'shop_id' => $shop->id,
                'device_code' => 'POS01',
                'receipt_number' => 'HW01-POS01-000001',
                'price_tier' => 'retail',
                'items' => [[
                    'product_id' => $product->id,
                    'unit_name' => 'bag',
                    'quantity' => '2.000',
                    'base_quantity' => '2.000',
                    'unit_price' => 18000,
                    'unit_cost' => 15000,
                    'line_total' => 36000,
                ]],
                'payments' => [['method' => 'credit', 'amount' => 36000]],
            ])
            ->assertStatus(500);

        // Credit sale with customer_id (split: 10,000 cash + 26,000 credit = 36,000 TZS)
        $saleId = (string) Str::uuid7();
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/sales', [
                'id' => $saleId,
                'shop_id' => $shop->id,
                'device_code' => 'POS01',
                'customer_id' => $customerId,
                'receipt_number' => 'HW01-POS01-000001',
                'price_tier' => 'retail',
                'sold_at' => $nowUtc,
                'items' => [[
                    'product_id' => $product->id,
                    'unit_name' => 'bag',
                    'quantity' => '2.000',
                    'base_quantity' => '2.000',
                    'unit_price' => 18000,
                    'unit_cost' => 15000,
                    'line_total' => 36000,
                ]],
                'payments' => [
                    ['method' => 'cash', 'amount' => 10000],
                    ['method' => 'credit', 'amount' => 26000],
                ],
            ])
            ->assertCreated();

        // Derived balance = 26,000
        $this->actingAs($cashier, 'sanctum')
            ->getJson("/api/v1/customers/{$customerId}/statement")
            ->assertOk()
            ->assertJsonPath('balance', 26000);

        // Cashier records partial credit payment of 15,000 via M-Pesa
        $this->actingAs($cashier, 'sanctum')
            ->postJson("/api/v1/customers/{$customerId}/payments", [
                'method' => 'mobile_money',
                'provider' => 'M-Pesa',
                'amount' => 15000,
                'paid_at' => $nowUtc,
            ])
            ->assertCreated()
            ->assertJsonPath('balance', 11000);

        $this->assertDatabaseHas(AuditLog::class, [
            'shop_id' => $shop->id,
            'action' => 'credit_payment_recorded',
            'entity_id' => $customerId,
        ]);

        // Overdue/outstanding endpoint lists customer with balance 11,000
        $this->actingAs($manager, 'sanctum')
            ->getJson("/api/v1/customers/overdue?shop_id={$shop->id}&days=0")
            ->assertOk()
            ->assertJsonPath('data.0.balance', 11000)
            ->assertJsonPath('data.0.is_overdue', true);

        // Cashier cannot record expense
        $this->actingAs($cashier, 'sanctum')
            ->postJson('/api/v1/expenses', [
                'shop_id' => $shop->id,
                'category' => 'Transport',
                'amount' => 2000,
            ])
            ->assertForbidden();

        // Manager records expense of 2,000 TZS
        $this->actingAs($manager, 'sanctum')
            ->postJson('/api/v1/expenses', [
                'shop_id' => $shop->id,
                'category' => 'Transport',
                'amount' => 2000,
                'note' => 'Boda delivery',
                'spent_at' => $nowUtc,
            ])
            ->assertCreated();

        // Cashier cannot view shop daily report
        $this->actingAs($cashier, 'sanctum')
            ->getJson("/api/v1/reports/daily?shop_id={$shop->id}&date={$todayDar}")
            ->assertForbidden();

        // Manager views daily report:
        // net_sales=36000, cogs=30000, gross_profit=6000, expenses=2000, net_profit=4000
        // cash=10000, mobile_money=15000, credit_given=26000, credit_collected=15000
        $this->actingAs($manager, 'sanctum')
            ->getJson("/api/v1/reports/daily?shop_id={$shop->id}&date={$todayDar}")
            ->assertOk()
            ->assertJsonPath('data.net_sales', 36000)
            ->assertJsonPath('data.cogs', 30000)
            ->assertJsonPath('data.gross_profit', 6000)
            ->assertJsonPath('data.expenses_total', 2000)
            ->assertJsonPath('data.net_profit', 4000)
            ->assertJsonPath('data.cash_collected', 10000)
            ->assertJsonPath('data.mobile_money_collected', 15000)
            ->assertJsonPath('data.credit_given', 26000)
            ->assertJsonPath('data.credit_collected', 15000);

        // Voiding the credit sale reverses the 26,000 credit charge
        $this->actingAs($manager, 'sanctum')
            ->postJson("/api/v1/sales/{$saleId}/void", ['reason' => 'Returned cement'])
            ->assertCreated();

        $this->assertSame(-15000, Customer::query()->findOrFail($customerId)->derivedBalance());
    }

    public function test_sync_push_handles_customer_credit_payment_and_expense_idempotently(): void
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

        $customerId = (string) Str::uuid7();
        $paymentEntryId = (string) Str::uuid7();
        $expenseId = (string) Str::uuid7();

        $batch = [
            'shop_id' => $shop->id,
            'device_code' => 'POS01',
            'mutations' => [
                [
                    'id' => (string) Str::uuid7(),
                    'entity_type' => 'customer',
                    'entity_id' => $customerId,
                    'action' => 'upsert',
                    'payload' => ['name' => 'Mama Juma Hardware', 'phone' => '+255700000002'],
                ],
                [
                    'id' => (string) Str::uuid7(),
                    'entity_type' => 'credit_payment',
                    'entity_id' => $paymentEntryId,
                    'action' => 'upsert',
                    'payload' => [
                        'customer_id' => $customerId,
                        'method' => 'cash',
                        'amount' => 5000,
                        'reason' => 'Deposit',
                    ],
                ],
                [
                    'id' => (string) Str::uuid7(),
                    'entity_type' => 'expense',
                    'entity_id' => $expenseId,
                    'action' => 'upsert',
                    'payload' => [
                        'category' => 'Utilities',
                        'amount' => 12000,
                        'note' => 'Electricity LUKU',
                    ],
                ],
            ],
        ];

        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $batch)
            ->assertOk()
            ->assertJsonCount(3, 'accepted')
            ->assertJsonCount(0, 'rejected');

        $this->actingAs($owner, 'sanctum')
            ->postJson('/api/v1/sync/push', $batch)
            ->assertOk()
            ->assertJsonCount(3, 'duplicates');

        $this->assertDatabaseHas(Customer::class, ['id' => $customerId, 'name' => 'Mama Juma Hardware']);
        $this->assertDatabaseHas(CreditEntry::class, ['id' => $paymentEntryId, 'amount' => -5000]);
        $this->assertDatabaseHas(Expense::class, ['id' => $expenseId, 'amount' => 12000]);
    }
}
