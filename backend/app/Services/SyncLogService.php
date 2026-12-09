<?php

namespace App\Services;

use App\Models\Device;
use App\Models\SyncChange;

class SyncLogService
{
    public function recordChange(
        int $shopId,
        string $entityType,
        string $entityId,
        string $action,
        array $payload,
    ): SyncChange {
        return SyncChange::query()->create([
            'shop_id' => $shopId,
            'entity_type' => $entityType,
            'entity_id' => $entityId,
            'action' => $action,
            'payload' => $payload,
            'created_at' => now()->utc(),
        ]);
    }

    /**
     * @return array{cursor: int, has_more: bool, changes: array<int, array<string, mixed>>}
     */
    public function pull(int $shopId, int $afterCursor, int $limit = 100, ?string $deviceCode = null): array
    {
        $rows = SyncChange::query()
            ->where('shop_id', $shopId)
            ->where('cursor', '>', $afterCursor)
            ->orderBy('cursor')
            ->limit($limit + 1)
            ->get();

        $hasMore = $rows->count() > $limit;
        $items = $rows->take($limit);
        $nextCursor = $items->isNotEmpty() ? (int) $items->last()->cursor : $afterCursor;

        if ($deviceCode !== null) {
            Device::query()
                ->where('shop_id', $shopId)
                ->where('device_code', $deviceCode)
                ->update([
                    'last_sync_at' => now()->utc(),
                    'last_cursor' => $nextCursor,
                ]);
        }

        return [
            'cursor' => $nextCursor,
            'has_more' => $hasMore,
            'changes' => $items->map(fn (SyncChange $change): array => [
                'cursor' => (int) $change->cursor,
                'entity_type' => $change->entity_type,
                'entity_id' => $change->entity_id,
                'action' => $change->action,
                'payload' => $change->payload,
                'created_at' => $change->created_at?->utc()->toIso8601String(),
            ])->values()->all(),
        ];
    }
}
