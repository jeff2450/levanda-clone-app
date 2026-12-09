<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('customers', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->string('name');
            $table->string('phone', 32)->nullable();
            $table->string('notes')->nullable();
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->index(['shop_id', 'name']);
            $table->index(['shop_id', 'phone']);
        });

        Schema::create('credit_entries', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignUuid('customer_id')->constrained('customers')->cascadeOnDelete();
            $table->string('entry_type', 24); // charge | payment | adjustment
            $table->bigInteger('amount'); // +charge, -payment, signed adjustment (TZS)
            $table->uuid('sale_id')->nullable();
            $table->uuid('payment_id')->nullable();
            $table->string('reason')->nullable();
            $table->foreignId('created_by')->constrained('users');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'customer_id', 'created_at']);
            $table->index(['shop_id', 'sale_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('credit_entries');
        Schema::dropIfExists('customers');
    }
};
