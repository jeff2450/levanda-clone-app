<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class SyncProcessedMutation extends Model
{
    public $timestamps = false;

    public $incrementing = false;

    protected $primaryKey = 'mutation_id';

    protected $keyType = 'string';

    protected $fillable = [
        'mutation_id',
        'shop_id',
        'device_code',
        'entity_type',
        'entity_id',
        'status',
        'processed_at',
    ];

    protected function casts(): array
    {
        return [
            'processed_at' => 'datetime',
        ];
    }
}
