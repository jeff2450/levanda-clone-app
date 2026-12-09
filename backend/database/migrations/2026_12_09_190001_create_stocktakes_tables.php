<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('stocktakes', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignId('created_by')->constrained('users');
            $table->string('note')->nullable();
            $table->timestamp('counted_at');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'counted_at']);
        });

        Schema::create('stocktake_items', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('stocktake_id')->constrained('stocktakes')->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products');
            $table->uuid('batch_id')->nullable();
            $table->decimal('expected_quantity', 12, 3);
            $table->decimal('counted_quantity', 12, 3);
            $table->decimal('variance_quantity', 12, 3);
            $table->timestamp('created_at')->useCurrent();
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('stocktake_items');
        Schema::dropIfExists('stocktakes');
    }
};
