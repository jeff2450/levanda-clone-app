<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('sales', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('device_id')->nullable()->constrained('devices')->nullOnDelete();
            $table->string('device_code', 16);
            $table->foreignId('cashier_id')->constrained('users');
            $table->uuid('customer_id')->nullable();
            $table->string('receipt_number', 64);
            $table->string('price_tier', 16); // retail | wholesale
            $table->bigInteger('subtotal_amount');
            $table->bigInteger('discount_amount')->default(0);
            $table->bigInteger('total_amount');
            $table->string('status', 24)->default('completed'); // completed | void_reversal
            $table->uuid('voided_sale_id')->nullable();
            $table->string('void_reason')->nullable();
            $table->timestamp('sold_at');
            $table->timestamp('created_at')->useCurrent();

            $table->unique(['shop_id', 'receipt_number']);
            $table->index(['shop_id', 'sold_at']);
            $table->index(['shop_id', 'voided_sale_id']);
        });

        Schema::create('sale_items', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('sale_id')->constrained('sales')->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products');
            $table->uuid('batch_id')->nullable();
            $table->string('unit_name', 32);
            $table->decimal('quantity', 12, 3);
            $table->decimal('base_quantity', 12, 3);
            $table->unsignedBigInteger('unit_price');
            $table->unsignedBigInteger('unit_cost');
            $table->bigInteger('discount_amount')->default(0);
            $table->bigInteger('line_total');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'sale_id']);
        });

        Schema::create('payments', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('sale_id')->nullable()->constrained('sales')->cascadeOnDelete();
            $table->uuid('customer_id')->nullable();
            $table->string('method', 32); // cash | mobile_money | credit
            $table->string('provider', 32)->nullable();
            $table->bigInteger('amount');
            $table->timestamp('paid_at');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'sale_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('payments');
        Schema::dropIfExists('sale_items');
        Schema::dropIfExists('sales');
    }
};
