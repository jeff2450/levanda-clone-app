<?php

namespace App\Models;

use App\Models\Concerns\UsesUuidV7;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Product extends Model
{
    use UsesUuidV7;

    protected $fillable = [
        'id',
        'shop_id',
        'category_id',
        'name',
        'sku',
        'barcode',
        'base_unit',
        'cost_price',
        'retail_price',
        'wholesale_price',
        'low_stock_threshold',
        'is_prescription_only',
        'is_controlled',
        'active',
    ];

    protected function casts(): array
    {
        return [
            'cost_price' => 'integer',
            'retail_price' => 'integer',
            'wholesale_price' => 'integer',
            'low_stock_threshold' => 'decimal:3',
            'is_prescription_only' => 'boolean',
            'is_controlled' => 'boolean',
            'active' => 'boolean',
        ];
    }

    public function shop(): BelongsTo
    {
        return $this->belongsTo(Shop::class);
    }

    public function category(): BelongsTo
    {
        return $this->belongsTo(Category::class);
    }

    public function units(): HasMany
    {
        return $this->hasMany(ProductUnit::class);
    }
}
