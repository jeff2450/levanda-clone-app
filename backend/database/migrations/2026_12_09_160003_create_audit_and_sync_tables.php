<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('audit_logs', function (Blueprint $table): void {
            $table->id();
            $table->foreignId('shop_id')->nullable()->constrained()->nullOnDelete();
            $table->foreignId('user_id')->nullable()->constrained()->nullOnDelete();
            $table->string('action', 64);
            $table->string('entity_type', 64);
            $table->string('entity_id', 64);
            $table->json('old_values')->nullable();
            $table->json('new_values')->nullable();
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'created_at']);
        });

        Schema::create('sync_changes', function (Blueprint $table): void {
            $table->id('cursor');
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->string('entity_type', 64);
            $table->string('entity_id', 64);
            $table->string('action', 32); // upsert | deactivate
            $table->json('payload');
            $table->timestamp('created_at')->useCurrent();

            $table->index(['shop_id', 'cursor']);
        });

        Schema::create('sync_processed_mutations', function (Blueprint $table): void {
            $table->uuid('mutation_id')->primary();
            $table->foreignId('shop_id')->constrained()->cascadeOnDelete();
            $table->string('device_code', 16);
            $table->string('entity_type', 64);
            $table->string('entity_id', 64);
            $table->string('status', 32);
            $table->timestamp('processed_at')->useCurrent();

            $table->index(['shop_id', 'device_code']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('sync_processed_mutations');
        Schema::dropIfExists('sync_changes');
        Schema::dropIfExists('audit_logs');
    }
};
