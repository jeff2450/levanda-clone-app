<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;

class StocktakeItem extends Model
{
    use UsesUuidV7;

    public const UPDATED_AT = null;

    protected $fillable = [
        'id',
        'shop_id',
        'stocktake_id',
        'product_id',
        'batch_id',
        'expected_quantity',
        'counted_quantity',
        'variance_quantity',
        'created_at',
    ];

    protected function casts(): array
    {
        return [
            'expected_quantity' => 'decimal:3',
            'counted_quantity' => 'decimal:3',
            'variance_quantity' => 'decimal:3',
            'created_at' => 'datetime',
        ];
    }
}
