<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('stock_levels', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products')->cascadeOnDelete();
            $table->uuid('batch_id')->nullable();
            $table->decimal('quantity', 12, 3)->default(0);
            $table->timestamp('updated_at')->nullable();

            $table->unique(['shop_id', 'product_id', 'batch_id']);
            $table->index(['shop_id', 'product_id']);
        });

        Schema::create('stock_movements', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products')->cascadeOnDelete();
            $table->uuid('batch_id')->nullable();
            $table->string('movement_type', 32); // stock_in | sale | void | refund | adjustment
            $table->decimal('quantity_delta', 12, 3);
            $table->unsignedBigInteger('unit_cost')->nullable();
            $table->string('reason')->nullable();
            $table->string('supplier_name')->nullable();
            $table->string('reference_type', 32)->nullable();
            $table->uuid('reference_id')->nullable();
            $table->foreignId('created_by')->constrained('users');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'product_id', 'created_at']);
            $table->index(['reference_type', 'reference_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('stock_movements');
        Schema::dropIfExists('stock_levels');
    }
};
