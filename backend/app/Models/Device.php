<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class Device extends Model
{
    use UsesUuidV7;

    protected $fillable = [
        'id',
        'shop_id',
        'device_code',
        'name',
        'platform',
        'last_sync_at',
        'last_cursor',
        'active',
    ];

    protected function casts(): array
    {
        return [
            'last_sync_at' => 'datetime',
            'last_cursor' => 'integer',
            'active' => 'boolean',
        ];
    }

    public function shop(): BelongsTo
    {
        return $this->belongsTo(Shop::class);
    }
}
