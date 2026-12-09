<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('categories', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->string('name');
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->unique(['shop_id', 'name']);
        });

        Schema::create('products', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('category_id')->nullable()->constrained('categories')->nullOnDelete();
            $table->string('name');
            $table->string('sku', 64);
            $table->string('barcode', 64)->nullable();
            $table->string('base_unit', 32);
            $table->unsignedBigInteger('cost_price');
            $table->unsignedBigInteger('retail_price');
            $table->unsignedBigInteger('wholesale_price');
            $table->decimal('low_stock_threshold', 12, 3)->default(0);
            $table->boolean('is_prescription_only')->default(false);
            $table->boolean('is_controlled')->default(false);
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->unique(['shop_id', 'sku']);
            $table->index(['shop_id', 'barcode']);
            $table->index(['shop_id', 'name']);
        });

        Schema::create('product_units', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products')->cascadeOnDelete();
            $table->string('unit_name', 32);
            $table->decimal('conversion_factor', 12, 3);
            $table->unsignedBigInteger('retail_price')->nullable();
            $table->unsignedBigInteger('wholesale_price')->nullable();
            $table->boolean('is_default_sell_unit')->default(false);
            $table->timestamps();

            $table->unique(['product_id', 'unit_name']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('product_units');
        Schema::dropIfExists('products');
        Schema::dropIfExists('categories');
    }
};
