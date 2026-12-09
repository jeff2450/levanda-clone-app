<?php

namespace App\Services;

use App\Models\AuditLog;

class AuditLogger
{
    public function log(
        ?int $shopId,
        ?int $userId,
        string $action,
        string $entityType,
        string $entityId,
        ?array $oldValues = null,
        ?array $newValues = null,
    ): AuditLog {
        return AuditLog::query()->create([
            'shop_id' => $shopId,
            'user_id' => $userId,
            'action' => $action,
            'entity_type' => $entityType,
            'entity_id' => $entityId,
            'old_values' => $oldValues,
            'new_values' => $newValues,
            'created_at' => now()->utc(),
        ]);
    }
}
