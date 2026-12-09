<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;
use Illuminate\Support\Facades\DB;

class StockLevelResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        $batch = $this->batch_id ? DB::table('batches')->where('id', $this->batch_id)->first() : null;

        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'product_id' => $this->product_id,
            'batch_id' => $this->batch_id,
            'batch_number' => $batch?->batch_number,
            'expiry_date' => $batch?->expiry_date,
            'batch_cost_price' => $batch ? (int) $batch->cost_price : null,
            'batch' => $batch ? [
                'id' => $batch->id,
                'batch_number' => $batch->batch_number,
                'expiry_date' => $batch->expiry_date,
                'cost_price' => (int) $batch->cost_price,
                'active' => (bool) $batch->active,
            ] : null,
            'quantity' => (string) $this->quantity,
            'updated_at' => $this->updated_at?->utc()->toIso8601String(),
        ];
    }
}
