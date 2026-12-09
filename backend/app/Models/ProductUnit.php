<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class ProductUnit extends Model
{
    use UsesUuidV7;

    protected $fillable = [
        'id',
        'shop_id',
        'product_id',
        'unit_name',
        'conversion_factor',
        'retail_price',
        'wholesale_price',
        'is_default_sell_unit',
    ];

    protected function casts(): array
    {
        return [
            'conversion_factor' => 'decimal:3',
            'retail_price' => 'integer',
            'wholesale_price' => 'integer',
            'is_default_sell_unit' => 'boolean',
        ];
    }

    public function shop(): BelongsTo
    {
        return $this->belongsTo(Shop::class);
    }

    public function product(): BelongsTo
    {
        return $this->belongsTo(Product::class);
    }
}
