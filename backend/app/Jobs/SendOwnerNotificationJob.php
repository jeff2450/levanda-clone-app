<?php

namespace App\Jobs;

use App\Contracts\FcmSender;
use App\Models\DeviceToken;
use App\Models\OwnerNotification;
use Illuminate\Contracts\Queue\ShouldQueue;
use Illuminate\Foundation\Queue\Queueable;

class SendOwnerNotificationJob implements ShouldQueue
{
    use Queueable;

    public function __construct(
        public readonly string $notificationId,
    ) {}

    public function handle(FcmSender $fcmSender): void
    {
        $notification = OwnerNotification::query()->find($this->notificationId);
        if (! $notification) {
            return;
        }

        $tokens = DeviceToken::query()
            ->where('user_id', $notification->user_id)
            ->pluck('token')
            ->all();

        $fcmSender->send(
            tokens: $tokens,
            title: $notification->title,
            body: $notification->body,
            data: [
                'notification_id' => $notification->id,
                'type' => $notification->type,
                'shop_id' => $notification->shop_id,
                ...($notification->payload ?? []),
            ],
        );
    }
}
