<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class ProductResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'category_id' => $this->category_id,
            'name' => $this->name,
            'sku' => $this->sku,
            'barcode' => $this->barcode,
            'base_unit' => $this->base_unit,
            'cost_price' => $this->cost_price,
            'retail_price' => $this->retail_price,
            'wholesale_price' => $this->wholesale_price,
            'low_stock_threshold' => (string) $this->low_stock_threshold,
            'is_prescription_only' => $this->is_prescription_only,
            'is_controlled' => $this->is_controlled,
            'active' => $this->active,
            'units' => ProductUnitResource::collection($this->whenLoaded('units')),
            'updated_at' => $this->updated_at?->utc()->toIso8601String(),
        ];
    }
}
