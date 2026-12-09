<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('device_tokens', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->string('token')->unique();
            $table->string('platform', 32)->default('android');
            $table->string('device_name')->nullable();
            $table->timestamp('last_seen_at')->nullable();
            $table->timestamps();
        });

        Schema::create('notification_settings', function (Blueprint $table): void {
            $table->id();
            $table->foreignId('user_id')->unique()->constrained()->cascadeOnDelete();
            $table->boolean('daily_summary_enabled')->default(true);
            $table->time('daily_summary_time')->default('20:00:00');
            $table->boolean('low_stock_enabled')->default(true);
            $table->boolean('near_expiry_enabled')->default(true);
            $table->unsignedInteger('near_expiry_days')->default(30);
            $table->boolean('credit_alerts_enabled')->default(true);
            $table->boolean('void_refund_enabled')->default(true);
            $table->boolean('price_change_enabled')->default(true);
            $table->boolean('stock_adjustment_enabled')->default(true);
            $table->boolean('large_sale_enabled')->default(false);
            $table->unsignedBigInteger('large_sale_threshold')->default(500000);
            $table->timestamps();
        });

        Schema::create('owner_notifications', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->foreignId('shop_id')->nullable()->constrained()->nullOnDelete();
            $table->string('type', 64);
            $table->string('title');
            $table->text('body');
            $table->json('payload')->nullable();
            $table->timestamp('read_at')->nullable();
            $table->timestamp('created_at')->useCurrent();

            $table->index(['user_id', 'created_at']);
        });

        Schema::create('daily_summaries', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->date('summary_date');
            $table->bigInteger('net_sales')->default(0);
            $table->bigInteger('net_profit')->default(0);
            $table->bigInteger('credit_given')->default(0);
            $table->unsignedInteger('low_stock_count')->default(0);
            $table->unsignedInteger('near_expiry_count')->default(0);
            $table->json('payload')->nullable();
            $table->timestamp('created_at')->useCurrent();

            $table->unique(['shop_id', 'summary_date']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('daily_summaries');
        Schema::dropIfExists('owner_notifications');
        Schema::dropIfExists('notification_settings');
        Schema::dropIfExists('device_tokens');
    }
};
