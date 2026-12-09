<?php

namespace App\Services;

use App\Contracts\FcmSender;
use Illuminate\Support\Facades\Log;

class LogFcmSender implements FcmSender
{
    /**
     * @param  array<int, string>  $tokens
     * @param  array<string, mixed>  $data
     */
    public function send(array $tokens, string $title, string $body, array $data = []): void
    {
        if ($tokens === []) {
            return;
        }

        Log::info('FCM push queued/sent', [
            'token_count' => count($tokens),
            'title' => $title,
            'body' => $body,
            'data' => $data,
        ]);
    }
}
