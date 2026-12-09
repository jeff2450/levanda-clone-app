<?php

namespace App\Services;

use App\Models\Batch;
use App\Models\DispensingLog;
use App\Models\Shop;
use App\Models\StockLevel;
use Carbon\CarbonImmutable;
use Illuminate\Support\Str;

class PharmacyService
{
    public function __construct(
        private readonly SyncLogService $syncLogService,
    ) {}

    public function upsertBatch(
        int $shopId,
        string $productId,
        string $batchNumber,
        string $expiryDateYmd,
        int $costPrice,
        ?string $batchId = null,
    ): Batch {
        $batch = Batch::query()
            ->where('shop_id', $shopId)
            ->where('product_id', $productId)
            ->where('batch_number', $batchNumber)
            ->first();

        if (! $batch) {
            $batch = Batch::query()->create([
                'id' => $batchId ?? (string) Str::uuid7(),
                'shop_id' => $shopId,
                'product_id' => $productId,
                'batch_number' => $batchNumber,
                'expiry_date' => $expiryDateYmd,
                'cost_price' => $costPrice,
                'active' => true,
            ]);
        }

        $this->syncLogService->recordChange(
            shopId: $shopId,
            entityType: 'batch',
            entityId: $batch->id,
            action: 'upsert',
            payload: $batch->toArray(),
        );

        return $batch;
    }

    /**
     * Selects oldest-expiry unexpired batches first (FEFO). Blocks expired batches.
     *
     * @return array<int, array{batch: Batch, quantity: float}>
     */
    public function allocateFefo(Shop $shop, string $productId, float $requiredBaseQty, ?string $explicitBatchId = null): array
    {
        $tz = $shop->timezone ?: 'Africa/Dar_es_Salaam';
        $todayYmd = CarbonImmutable::now($tz)->format('Y-m-d');

        if ($explicitBatchId !== null) {
            $batch = Batch::query()
                ->where('id', $explicitBatchId)
                ->where('shop_id', $shop->id)
                ->where('product_id', $productId)
                ->firstOrFail();

            if ($batch->expiry_date->format('Y-m-d') <= $todayYmd) {
                throw new \RuntimeException("Batch {$batch->batch_number} is expired ({$batch->expiry_date->format('Y-m-d')}) and cannot be sold.");
            }

            $level = StockLevel::query()
                ->where('shop_id', $shop->id)
                ->where('product_id', $productId)
                ->where('batch_id', $batch->id)
                ->lockForUpdate()
                ->first();

            $avail = $level ? (float) $level->quantity : 0.0;
            if ($avail + 0.0001 < $requiredBaseQty && ! $shop->allow_negative_stock) {
                throw new \RuntimeException("Insufficient stock in batch {$batch->batch_number}.");
            }

            return [['batch' => $batch, 'quantity' => $requiredBaseQty]];
        }

        $unexpiredBatches = Batch::query()
            ->where('shop_id', $shop->id)
            ->where('product_id', $productId)
            ->where('active', true)
            ->whereDate('expiry_date', '>', $todayYmd)
            ->orderBy('expiry_date')
            ->orderBy('id')
            ->get();

        $remaining = $requiredBaseQty;
        $allocations = [];

        foreach ($unexpiredBatches as $batch) {
            if ($remaining <= 0.0001) {
                break;
            }

            $level = StockLevel::query()
                ->where('shop_id', $shop->id)
                ->where('product_id', $productId)
                ->where('batch_id', $batch->id)
                ->lockForUpdate()
                ->first();

            $avail = $level ? (float) $level->quantity : 0.0;
            if ($avail <= 0.0001) {
                continue;
            }

            $take = min($remaining, $avail);
            $allocations[] = ['batch' => $batch, 'quantity' => $take];
            $remaining -= $take;
        }

        if ($remaining > 0.0001) {
            throw new \RuntimeException('Insufficient unexpired batch stock available (expired batches are blocked).');
        }

        return $allocations;
    }

    /**
     * @return array<int, array<string, mixed>>
     */
    public function expiringBatches(Shop $shop, int $withinDays = 90): array
    {
        $tz = $shop->timezone ?: 'Africa/Dar_es_Salaam';
        $today = CarbonImmutable::now($tz)->startOfDay();
        $cutoff = $today->addDays($withinDays)->format('Y-m-d');

        $batches = Batch::query()
            ->with('product')
            ->where('shop_id', $shop->id)
            ->where('active', true)
            ->whereDate('expiry_date', '<=', $cutoff)
            ->orderBy('expiry_date')
            ->get();

        $levels = StockLevel::query()
            ->where('shop_id', $shop->id)
            ->whereIn('batch_id', $batches->pluck('id'))
            ->get()
            ->keyBy('batch_id');

        $result = [];
        foreach ($batches as $batch) {
            $qty = (float) ($levels->get($batch->id)?->quantity ?? 0);
            if ($qty <= 0.0001) {
                continue;
            }
            $daysRemaining = (int) $today->diffInDays($batch->expiry_date->startOfDay(), false);
            $result[] = [
                'batch_id' => $batch->id,
                'product_id' => $batch->product_id,
                'product_name' => $batch->product?->name,
                'sku' => $batch->product?->sku,
                'batch_number' => $batch->batch_number,
                'expiry_date' => $batch->expiry_date->format('Y-m-d'),
                'days_remaining' => $daysRemaining,
                'is_expired' => $daysRemaining <= 0,
                'quantity' => number_format($qty, 3, '.', ''),
            ];
        }

        return $result;
    }

    /**
     * @param  array<string, mixed>  $data
     */
    public function recordDispensingLog(array $data): DispensingLog
    {
        return DispensingLog::query()->create([
            'id' => (string) ($data['id'] ?? Str::uuid7()),
            'shop_id' => $data['shop_id'],
            'sale_id' => $data['sale_id'],
            'sale_item_id' => $data['sale_item_id'],
            'product_id' => $data['product_id'],
            'batch_id' => $data['batch_id'] ?? null,
            'pharmacist_id' => $data['pharmacist_id'],
            'quantity' => $data['quantity'],
            'patient_name' => $data['patient_name'] ?? null,
            'prescriber_name' => $data['prescriber_name'] ?? null,
            'prescription_ref' => $data['prescription_ref'] ?? null,
            'notes' => $data['notes'] ?? null,
            'dispensed_at' => $data['dispensed_at'] ?? now()->utc(),
            'created_at' => now()->utc(),
        ]);
    }
}
