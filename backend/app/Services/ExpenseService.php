<?php

namespace App\Services;

use App\Models\Expense;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class ExpenseService
{
    public function __construct(
        private readonly AuditLogger $auditLogger,
        private readonly SyncLogService $syncLogService,
    ) {}

    /**
     * @param  array<string, mixed>  $data
     */
    public function recordExpense(int $shopId, int $userId, array $data): Expense
    {
        return DB::transaction(function () use ($shopId, $userId, $data): Expense {
            $expenseId = (string) ($data['id'] ?? Str::uuid7());
            $existing = Expense::query()
                ->where('id', $expenseId)
                ->where('shop_id', $shopId)
                ->first();

            if ($existing) {
                return $existing;
            }

            $expense = Expense::query()->create([
                'id' => $expenseId,
                'shop_id' => $shopId,
                'category' => (string) $data['category'],
                'amount' => (int) $data['amount'],
                'note' => $data['note'] ?? null,
                'spent_at' => $data['spent_at'] ?? now()->utc(),
                'created_by' => $userId,
                'created_at' => now()->utc(),
            ]);

            $this->auditLogger->log(
                shopId: $shopId,
                userId: $userId,
                action: 'expense_recorded',
                entityType: 'expense',
                entityId: $expense->id,
                newValues: [
                    'category' => $expense->category,
                    'amount' => $expense->amount,
                    'note' => $expense->note,
                ],
            );

            $this->syncLogService->recordChange(
                shopId: $shopId,
                entityType: 'expense',
                entityId: $expense->id,
                action: 'upsert',
                payload: $expense->toArray(),
            );

            return $expense;
        });
    }
}
