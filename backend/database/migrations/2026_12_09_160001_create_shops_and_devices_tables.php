<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('shops', function (Blueprint $table): void {
            $table->id();
            $table->string('code', 16)->unique();
            $table->string('name');
            $table->string('shop_type', 32); // hardware | pharmacy
            $table->boolean('allow_negative_stock')->default(false);
            $table->time('closing_time')->default('20:00:00');
            $table->string('timezone', 64)->default('Africa/Dar_es_Salaam');
            $table->boolean('active')->default(true);
            $table->timestamps();
        });

        Schema::create('shop_user', function (Blueprint $table): void {
            $table->id();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->string('role', 32); // owner | manager | cashier | pharmacist
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->unique(['shop_id', 'user_id']);
        });

        Schema::create('devices', function (Blueprint $table): void {
            $table->uuid('id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->string('device_code', 16);
            $table->string('name');
            $table->string('platform', 32); // desktop | android
            $table->timestamp('last_sync_at')->nullable();
            $table->unsignedBigInteger('last_cursor')->default(0);
            $table->boolean('active')->default(true);
            $table->timestamps();

            $table->unique(['shop_id', 'device_code']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('devices');
        Schema::dropIfExists('shop_user');
        Schema::dropIfExists('shops');
    }
};
