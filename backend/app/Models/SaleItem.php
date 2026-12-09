<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class SaleItem extends Model
{
    use UsesUuidV7;

    public const UPDATED_AT = null;

    protected $fillable = [
        'id',
        'shop_id',
        'sale_id',
        'product_id',
        'batch_id',
        'unit_name',
        'quantity',
        'base_quantity',
        'unit_price',
        'unit_cost',
        'discount_amount',
        'line_total',
        'created_at',
    ];

    protected function casts(): array
    {
        return [
            'quantity' => 'decimal:3',
            'base_quantity' => 'decimal:3',
            'unit_price' => 'integer',
            'unit_cost' => 'integer',
            'discount_amount' => 'integer',
            'line_total' => 'integer',
            'created_at' => 'datetime',
        ];
    }

    public function sale(): BelongsTo
    {
        return $this->belongsTo(Sale::class);
    }

    public function product(): BelongsTo
    {
        return $this->belongsTo(Product::class);
    }
}
