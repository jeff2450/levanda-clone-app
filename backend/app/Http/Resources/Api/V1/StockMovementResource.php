<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class StockMovementResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'product_id' => $this->product_id,
            'batch_id' => $this->batch_id,
            'movement_type' => $this->movement_type,
            'quantity_delta' => (string) $this->quantity_delta,
            'unit_cost' => $this->unit_cost,
            'reason' => $this->reason,
            'supplier_name' => $this->supplier_name,
            'reference_type' => $this->reference_type,
            'reference_id' => $this->reference_id,
            'created_by' => $this->created_by,
            'created_at' => $this->created_at?->utc()->toIso8601String(),
        ];
    }
}
