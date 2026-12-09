<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class CustomerResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'name' => $this->name,
            'phone' => $this->phone,
            'notes' => $this->notes,
            'active' => $this->active,
            'balance' => isset($this->credit_entries_sum_amount)
                ? (int) $this->credit_entries_sum_amount
                : $this->derivedBalance(),
            'updated_at' => $this->updated_at?->utc()->toIso8601String(),
        ];
    }
}
