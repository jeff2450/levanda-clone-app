<?php

namespace Database\Seeders;

use App\Enums\ShopRole;
use App\Models\Category;
use App\Models\Device;
use App\Models\Product;
use App\Models\ProductUnit;
use App\Models\Shop;
use App\Models\StockMovement;
use App\Models\User;
use App\Services\StockService;
use App\Services\SyncLogService;
use Illuminate\Database\Seeder;
use Illuminate\Support\Facades\Hash;

class DatabaseSeeder extends Seeder
{
    public function run(): void
    {
        $owner = User::query()->firstOrCreate(
            ['email' => 'owner@shopmanager.local'],
            [
                'name' => 'Shop Owner',
                'phone' => '+255700000001',
                'password' => Hash::make('password'),
                'active' => true,
            ],
        );

        $pharmacist = User::query()->firstOrCreate(
            ['email' => 'pharmacist@shopmanager.local'],
            [
                'name' => 'Chief Pharmacist',
                'phone' => '+255700000002',
                'password' => Hash::make('password'),
                'active' => true,
            ],
        );

        $hardware = Shop::query()->firstOrCreate(
            ['code' => 'HW01'],
            [
                'name' => 'Main Hardware & Building Materials',
                'shop_type' => 'hardware',
                'allow_negative_stock' => false,
                'closing_time' => '19:30:00',
                'timezone' => 'Africa/Dar_es_Salaam',
                'active' => true,
            ],
        );

        $pharmacy = Shop::query()->firstOrCreate(
            ['code' => 'PH01'],
            [
                'name' => 'Main Pharmacy',
                'shop_type' => 'pharmacy',
                'allow_negative_stock' => false,
                'closing_time' => '21:00:00',
                'timezone' => 'Africa/Dar_es_Salaam',
                'active' => true,
            ],
        );

        $hardware->users()->syncWithoutDetaching([
            $owner->id => ['role' => ShopRole::Owner->value, 'active' => true],
        ]);
        $pharmacy->users()->syncWithoutDetaching([
            $owner->id => ['role' => ShopRole::Owner->value, 'active' => true],
            $pharmacist->id => ['role' => ShopRole::Pharmacist->value, 'active' => true],
        ]);

        Device::query()->firstOrCreate(
            ['shop_id' => $hardware->id, 'device_code' => 'POS01'],
            ['name' => 'Hardware Counter PC 1', 'platform' => 'desktop', 'active' => true],
        );
        Device::query()->firstOrCreate(
            ['shop_id' => $pharmacy->id, 'device_code' => 'POS01'],
            ['name' => 'Pharmacy Counter PC 1', 'platform' => 'desktop', 'active' => true],
        );

        $syncLog = app(SyncLogService::class);
        $stockService = app(StockService::class);

        $cementCategory = Category::query()->firstOrCreate(
            ['shop_id' => $hardware->id, 'name' => 'Cement & Aggregates'],
            ['active' => true],
        );

        $cable = Product::query()->firstOrCreate(
            ['shop_id' => $hardware->id, 'sku' => 'EL-CABLE-25'],
            [
                'category_id' => $cementCategory->id,
                'name' => 'Twin & Earth Cable 2.5mm',
                'barcode' => '620000000001',
                'base_unit' => 'metre',
                'cost_price' => 1800,
                'retail_price' => 2500,
                'wholesale_price' => 2200,
                'low_stock_threshold' => '50.000',
                'active' => true,
            ],
        );

        ProductUnit::query()->firstOrCreate(
            ['product_id' => $cable->id, 'unit_name' => 'roll'],
            [
                'shop_id' => $hardware->id,
                'conversion_factor' => '100.000',
                'retail_price' => 240000,
                'wholesale_price' => 215000,
                'is_default_sell_unit' => false,
            ],
        );

        $cement = Product::query()->firstOrCreate(
            ['shop_id' => $hardware->id, 'sku' => 'CEM-50KG'],
            [
                'category_id' => $cementCategory->id,
                'name' => 'Twiga Cement 50kg',
                'barcode' => '620000000003',
                'base_unit' => 'bag',
                'cost_price' => 15500,
                'retail_price' => 18000,
                'wholesale_price' => 17000,
                'low_stock_threshold' => '20.000',
                'active' => true,
            ],
        );

        if (! StockMovement::query()->where('product_id', $cable->id)->exists()) {
            $syncLog->recordChange($hardware->id, 'product', $cable->id, 'upsert', $cable->load('units')->toArray());
            $stockService->recordStockIn($hardware->id, $owner->id, [
                'product_id' => $cable->id,
                'quantity' => '500.000',
                'unit_cost' => 1800,
                'reason' => 'Initial stock',
            ]);
        }

        if (! StockMovement::query()->where('product_id', $cement->id)->exists()) {
            $syncLog->recordChange($hardware->id, 'product', $cement->id, 'upsert', $cement->load('units')->toArray());
            $stockService->recordStockIn($hardware->id, $owner->id, [
                'product_id' => $cement->id,
                'quantity' => '120.000',
                'unit_cost' => 15500,
                'reason' => 'Initial stock',
            ]);
        }

        $medsCategory = Category::query()->firstOrCreate(
            ['shop_id' => $pharmacy->id, 'name' => 'Medicines'],
            ['active' => true],
        );

        $para = Product::query()->firstOrCreate(
            ['shop_id' => $pharmacy->id, 'sku' => 'MED-PARA-500'],
            [
                'category_id' => $medsCategory->id,
                'name' => 'Paracetamol 500mg',
                'barcode' => '620000000002',
                'base_unit' => 'tablet',
                'cost_price' => 50,
                'retail_price' => 100,
                'wholesale_price' => 80,
                'low_stock_threshold' => '100.000',
                'is_prescription_only' => false,
                'is_controlled' => false,
                'active' => true,
            ],
        );

        $amox = Product::query()->firstOrCreate(
            ['shop_id' => $pharmacy->id, 'sku' => 'MED-AMOX-500'],
            [
                'category_id' => $medsCategory->id,
                'name' => 'Amoxicillin 500mg',
                'barcode' => '620000000004',
                'base_unit' => 'capsule',
                'cost_price' => 200,
                'retail_price' => 350,
                'wholesale_price' => 300,
                'low_stock_threshold' => '50.000',
                'is_prescription_only' => true,
                'is_controlled' => false,
                'active' => true,
            ],
        );

        if (! StockMovement::query()->where('product_id', $para->id)->exists()) {
            $syncLog->recordChange($pharmacy->id, 'product', $para->id, 'upsert', $para->load('units')->toArray());
            $stockService->recordStockIn($pharmacy->id, $pharmacist->id, [
                'product_id' => $para->id,
                'batch_number' => 'PARA-2027A',
                'expiry_date' => '2027-06-30',
                'quantity' => '1000.000',
                'unit_cost' => 50,
                'reason' => 'Initial pharmacy batch',
            ]);
        }

        if (! StockMovement::query()->where('product_id', $amox->id)->exists()) {
            $syncLog->recordChange($pharmacy->id, 'product', $amox->id, 'upsert', $amox->load('units')->toArray());
            $stockService->recordStockIn($pharmacy->id, $pharmacist->id, [
                'product_id' => $amox->id,
                'batch_number' => 'AMOX-2027B',
                'expiry_date' => '2027-03-31',
                'quantity' => '200.000',
                'unit_cost' => 200,
                'reason' => 'Initial pharmacy batch',
            ]);
        }
    }
}
