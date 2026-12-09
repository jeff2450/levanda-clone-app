<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;
use Illuminate\Support\Carbon;

class ShopResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'code' => $this->code,
            'name' => $this->name,
            'shop_type' => $this->shop_type,
            'allow_negative_stock' => $this->allow_negative_stock,
            'closing_time' => $this->closing_time,
            'timezone' => $this->timezone,
            'last_sync_at' => $this->last_sync_at ? Carbon::parse($this->last_sync_at)->utc()->toIso8601String() : null,
            'active' => $this->active,
            'role' => $this->whenPivotLoaded('shop_user', fn () => $this->pivot->role),
        ];
    }
}
