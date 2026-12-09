<?php

namespace App\Services;

use App\Enums\ShopRole;
use App\Jobs\SendOwnerNotificationJob;
use App\Models\NotificationSetting;
use App\Models\OwnerNotification;
use App\Models\Shop;
use App\Models\User;

class OwnerNotificationService
{
    public function settingsForUser(User $user): NotificationSetting
    {
        return NotificationSetting::query()->firstOrCreate(
            ['user_id' => $user->id],
            [
                'daily_summary_enabled' => true,
                'daily_summary_time' => '20:00:00',
                'low_stock_enabled' => true,
                'near_expiry_enabled' => true,
                'near_expiry_days' => 30,
                'credit_alerts_enabled' => true,
                'void_refund_enabled' => true,
                'price_change_enabled' => true,
                'stock_adjustment_enabled' => true,
                'large_sale_enabled' => false,
                'large_sale_threshold' => 500000,
            ],
        );
    }

    /**
     * @param  array<string, mixed>  $payload
     */
    public function notifyShopOwners(
        Shop $shop,
        string $type,
        string $title,
        string $body,
        array $payload = [],
        ?int $saleAmountForThreshold = null,
    ): void {
        $owners = $shop->users()
            ->where('users.active', true)
            ->wherePivot('active', true)
            ->wherePivot('role', ShopRole::Owner->value)
            ->get();

        foreach ($owners as $owner) {
            $settings = $this->settingsForUser($owner);
            if (! $this->isTypeEnabled($settings, $type, $saleAmountForThreshold)) {
                continue;
            }

            $notification = OwnerNotification::query()->create([
                'user_id' => $owner->id,
                'shop_id' => $shop->id,
                'type' => $type,
                'title' => $title,
                'body' => $body,
                'payload' => $payload,
                'created_at' => now()->utc(),
            ]);

            SendOwnerNotificationJob::dispatch($notification->id)->afterCommit();
        }
    }

    private function isTypeEnabled(NotificationSetting $settings, string $type, ?int $saleAmount): bool
    {
        return match ($type) {
            'daily_summary' => $settings->daily_summary_enabled,
            'low_stock' => $settings->low_stock_enabled,
            'near_expiry' => $settings->near_expiry_enabled,
            'credit_given', 'credit_paid' => $settings->credit_alerts_enabled,
            'sale_voided', 'sale_refunded' => $settings->void_refund_enabled,
            'price_change' => $settings->price_change_enabled,
            'stock_adjustment' => $settings->stock_adjustment_enabled,
            'large_sale' => $settings->large_sale_enabled
                && ($saleAmount ?? 0) >= $settings->large_sale_threshold,
            default => true,
        };
    }
}
