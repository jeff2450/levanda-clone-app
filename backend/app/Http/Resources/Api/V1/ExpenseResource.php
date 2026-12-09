<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class ExpenseResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'category' => $this->category,
            'amount' => $this->amount,
            'note' => $this->note,
            'spent_at' => $this->spent_at?->utc()->toIso8601String(),
            'created_by' => $this->created_by,
        ];
    }
}
