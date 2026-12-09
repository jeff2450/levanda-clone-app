<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('batches', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products')->cascadeOnDelete();
            $table->string('batch_number', 64);
            $table->date('expiry_date');
            $table->unsignedBigInteger('cost_price');
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->unique(['shop_id', 'product_id', 'batch_number']);
            $table->index(['shop_id', 'expiry_date']);
        });

        Schema::create('dispensing_logs', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('sale_id')->constrained('sales')->cascadeOnDelete();
            $table->foreignUuid('sale_item_id')->constrained('sale_items')->cascadeOnDelete();
            $table->foreignUuid('product_id')->constrained('products');
            $table->foreignUuid('batch_id')->nullable()->constrained('batches')->nullOnDelete();
            $table->foreignId('pharmacist_id')->constrained('users');
            $table->decimal('quantity', 12, 3);
            $table->string('patient_name')->nullable();
            $table->string('prescriber_name')->nullable();
            $table->string('prescription_ref', 64)->nullable();
            $table->string('notes')->nullable();
            $table->timestamp('dispensed_at');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'dispensed_at']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('dispensing_logs');
        Schema::dropIfExists('batches');
    }
};
