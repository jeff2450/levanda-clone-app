<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class NotificationSetting extends Model
{
    protected $fillable = [
        'user_id',
        'daily_summary_enabled',
        'daily_summary_time',
        'low_stock_enabled',
        'near_expiry_enabled',
        'near_expiry_days',
        'credit_alerts_enabled',
        'void_refund_enabled',
        'price_change_enabled',
        'stock_adjustment_enabled',
        'large_sale_enabled',
        'large_sale_threshold',
    ];

    protected function casts(): array
    {
        return [
            'daily_summary_enabled' => 'boolean',
            'low_stock_enabled' => 'boolean',
            'near_expiry_enabled' => 'boolean',
            'near_expiry_days' => 'integer',
            'credit_alerts_enabled' => 'boolean',
            'void_refund_enabled' => 'boolean',
            'price_change_enabled' => 'boolean',
            'stock_adjustment_enabled' => 'boolean',
            'large_sale_enabled' => 'boolean',
            'large_sale_threshold' => 'integer',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }
}
