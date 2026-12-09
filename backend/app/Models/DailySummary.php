<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class DailySummary extends Model
{
    use UsesUuidV7;

    public const UPDATED_AT = null;

    protected $fillable = [
        'id',
        'shop_id',
        'summary_date',
        'net_sales',
        'net_profit',
        'credit_given',
        'low_stock_count',
        'near_expiry_count',
        'payload',
        'created_at',
    ];

    protected function casts(): array
    {
        return [
            'summary_date' => 'date:Y-m-d',
            'net_sales' => 'integer',
            'net_profit' => 'integer',
            'credit_given' => 'integer',
            'low_stock_count' => 'integer',
            'near_expiry_count' => 'integer',
            'payload' => 'array',
            'created_at' => 'datetime',
        ];
    }

    public function shop(): BelongsTo
    {
        return $this->belongsTo(Shop::class);
    }
}
