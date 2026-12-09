<?php

namespace App\Services;

use App\Models\CreditEntry;
use App\Models\Customer;
use App\Models\Payment;
use App\Models\Shop;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class CreditService
{
    public function __construct(
        private readonly AuditLogger $auditLogger,
        private readonly SyncLogService $syncLogService,
        private readonly OwnerNotificationService $notificationService,
    ) {}

    /**
     * @param  array<string, mixed>  $data
     */
    public function createOrUpdateCustomer(int $shopId, array $data): Customer
    {
        return DB::transaction(function () use ($shopId, $data): Customer {
            $customerId = (string) ($data['id'] ?? Str::uuid7());

            $customer = Customer::query()->updateOrCreate(
                ['id' => $customerId, 'shop_id' => $shopId],
                [
                    'name' => (string) $data['name'],
                    'phone' => $data['phone'] ?? null,
                    'notes' => $data['notes'] ?? null,
                    'active' => (bool) ($data['active'] ?? true),
                ],
            );

            $this->syncLogService->recordChange(
                shopId: $shopId,
                entityType: 'customer',
                entityId: $customer->id,
                action: $customer->active ? 'upsert' : 'deactivate',
                payload: $customer->toArray(),
            );

            return $customer;
        });
    }

    public function recordSaleCharge(
        int $shopId,
        string $customerId,
        string $saleId,
        int $amount,
        int $userId,
        string $reason,
        ?string $entryId = null,
        ?string $createdAt = null,
    ): CreditEntry {
        if ($amount <= 0) {
            throw new \InvalidArgumentException('Credit charge amount must be positive.');
        }

        Customer::query()
            ->where('id', $customerId)
            ->where('shop_id', $shopId)
            ->firstOrFail();

        $id = $entryId ?? (string) Str::uuid7();
        $existing = CreditEntry::query()->where('id', $id)->first();
        if ($existing) {
            return $existing;
        }

        $entry = CreditEntry::query()->create([
            'id' => $id,
            'shop_id' => $shopId,
            'customer_id' => $customerId,
            'entry_type' => 'charge',
            'amount' => $amount,
            'sale_id' => $saleId,
            'reason' => $reason,
            'created_by' => $userId,
            'created_at' => $createdAt ?? now()->utc(),
        ]);

        $this->syncLogService->recordChange(
            shopId: $shopId,
            entityType: 'credit_entry',
            entityId: $entry->id,
            action: 'upsert',
            payload: $entry->toArray(),
        );

        return $entry;
    }

    public function recordVoidAdjustment(
        int $shopId,
        string $customerId,
        string $reversalSaleId,
        int $amountToReverse,
        int $userId,
        string $reason,
    ): CreditEntry {
        Customer::query()
            ->where('id', $customerId)
            ->where('shop_id', $shopId)
            ->firstOrFail();

        $entry = CreditEntry::query()->create([
            'id' => (string) Str::uuid7(),
            'shop_id' => $shopId,
            'customer_id' => $customerId,
            'entry_type' => 'adjustment',
            'amount' => -abs($amountToReverse),
            'sale_id' => $reversalSaleId,
            'reason' => $reason,
            'created_by' => $userId,
            'created_at' => now()->utc(),
        ]);

        $this->syncLogService->recordChange(
            shopId: $shopId,
            entityType: 'credit_entry',
            entityId: $entry->id,
            action: 'upsert',
            payload: $entry->toArray(),
        );

        return $entry;
    }

    /**
     * @param  array<string, mixed>  $data
     * @return array{payment: Payment, entry: CreditEntry, balance: int}
     */
    public function recordCreditPayment(int $shopId, string $customerId, int $userId, array $data): array
    {
        return DB::transaction(function () use ($shopId, $customerId, $userId, $data): array {
            $customer = Customer::query()
                ->where('id', $customerId)
                ->where('shop_id', $shopId)
                ->firstOrFail();

            $entryId = (string) ($data['id'] ?? Str::uuid7());
            $existingEntry = CreditEntry::query()
                ->where('id', $entryId)
                ->where('shop_id', $shopId)
                ->first();

            if ($existingEntry) {
                $existingPayment = Payment::query()->find($existingEntry->payment_id);

                return [
                    'payment' => $existingPayment,
                    'entry' => $existingEntry,
                    'balance' => $customer->derivedBalance(),
                ];
            }

            $amount = (int) $data['amount'];
            if ($amount <= 0) {
                throw new \InvalidArgumentException('Credit payment amount must be positive.');
            }

            $paidAt = $data['paid_at'] ?? now()->utc();
            $paymentId = (string) ($data['payment_id'] ?? Str::uuid7());
            $method = (string) ($data['method'] ?? 'cash');
            if (! in_array($method, ['cash', 'mobile_money'], true)) {
                throw new \InvalidArgumentException('Credit payment method must be cash or mobile_money.');
            }

            $payment = Payment::query()->create([
                'id' => $paymentId,
                'shop_id' => $shopId,
                'sale_id' => null,
                'customer_id' => $customer->id,
                'method' => $method,
                'provider' => $data['provider'] ?? null,
                'amount' => $amount,
                'paid_at' => $paidAt,
                'created_at' => now()->utc(),
            ]);

            $entry = CreditEntry::query()->create([
                'id' => $entryId,
                'shop_id' => $shopId,
                'customer_id' => $customer->id,
                'entry_type' => 'payment',
                'amount' => -$amount,
                'payment_id' => $payment->id,
                'reason' => $data['reason'] ?? 'Credit payment',
                'created_by' => $userId,
                'created_at' => $paidAt,
            ]);

            $this->auditLogger->log(
                shopId: $shopId,
                userId: $userId,
                action: 'credit_payment_recorded',
                entityType: 'customer',
                entityId: $customer->id,
                newValues: [
                    'payment_id' => $payment->id,
                    'entry_id' => $entry->id,
                    'amount' => $amount,
                    'method' => $method,
                ],
            );

            $this->syncLogService->recordChange(
                shopId: $shopId,
                entityType: 'credit_entry',
                entityId: $entry->id,
                action: 'upsert',
                payload: $entry->toArray(),
            );

            $shop = Shop::query()->find($shopId);
            if ($shop) {
                $this->notificationService->notifyShopOwners(
                    shop: $shop,
                    type: 'credit_paid',
                    title: "{$shop->code}: Credit Payment ({$amount} TZS)",
                    body: "{$customer->name} paid {$amount} TZS ({$method}).",
                    payload: ['customer_id' => $customer->id, 'amount' => $amount],
                );
            }

            return [
                'payment' => $payment,
                'entry' => $entry,
                'balance' => $customer->derivedBalance(),
            ];
        });
    }

    /**
     * @return array{customer: Customer, balance: int, entries: array<int, array<string, mixed>>}
     */
    public function statement(Customer $customer): array
    {
        $entries = $customer->creditEntries()
            ->orderBy('created_at')
            ->orderBy('id')
            ->get();

        $running = 0;
        $rows = [];
        foreach ($entries as $entry) {
            $running += (int) $entry->amount;
            $rows[] = [
                'id' => $entry->id,
                'entry_type' => $entry->entry_type,
                'amount' => (int) $entry->amount,
                'running_balance' => $running,
                'sale_id' => $entry->sale_id,
                'payment_id' => $entry->payment_id,
                'reason' => $entry->reason,
                'created_at' => $entry->created_at?->utc()->toIso8601String(),
            ];
        }

        return [
            'customer' => $customer,
            'balance' => $running,
            'entries' => $rows,
        ];
    }

    /**
     * @return array<int, array<string, mixed>>
     */
    public function overdueList(int $shopId, int $overdueDays = 30): array
    {
        $cutoff = now()->utc()->subDays($overdueDays);

        $customers = Customer::query()
            ->where('shop_id', $shopId)
            ->where('active', true)
            ->with('creditEntries')
            ->orderBy('name')
            ->get();

        $list = [];
        foreach ($customers as $customer) {
            $balance = (int) $customer->creditEntries->sum('amount');
            if ($balance <= 0) {
                continue;
            }

            $oldestCharge = $customer->creditEntries
                ->where('entry_type', 'charge')
                ->sortBy('created_at')
                ->first();

            $isOverdue = $oldestCharge !== null && $oldestCharge->created_at !== null && $oldestCharge->created_at->lte($cutoff);

            $list[] = [
                'customer_id' => $customer->id,
                'name' => $customer->name,
                'phone' => $customer->phone,
                'balance' => $balance,
                'oldest_charge_at' => $oldestCharge?->created_at?->utc()->toIso8601String(),
                'is_overdue' => $isOverdue,
            ];
        }

        return $list;
    }
}
