<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class UserResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'name' => $this->name,
            'email' => $this->email,
            'phone' => $this->phone,
            'active' => $this->active,
            'shops' => $this->whenLoaded('shops', fn () => $this->shops->map(fn ($shop): array => [
                'id' => $shop->id,
                'code' => $shop->code,
                'name' => $shop->name,
                'shop_type' => $shop->shop_type,
                'role' => $shop->pivot->role,
            ])->values()),
        ];
    }
}
