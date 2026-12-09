<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class ProductUnitResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'unit_name' => $this->unit_name,
            'conversion_factor' => (string) $this->conversion_factor,
            'retail_price' => $this->retail_price,
            'wholesale_price' => $this->wholesale_price,
            'is_default_sell_unit' => $this->is_default_sell_unit,
        ];
    }
}
