<?php

namespace App\Http\Resources\Api\V1;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class SaleResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'shop_id' => $this->shop_id,
            'device_code' => $this->device_code,
            'cashier_id' => $this->cashier_id,
            'customer_id' => $this->customer_id,
            'receipt_number' => $this->receipt_number,
            'price_tier' => $this->price_tier,
            'subtotal_amount' => $this->subtotal_amount,
            'discount_amount' => $this->discount_amount,
            'total_amount' => $this->total_amount,
            'status' => $this->status,
            'voided_sale_id' => $this->voided_sale_id,
            'void_reason' => $this->void_reason,
            'sold_at' => $this->sold_at?->utc()->toIso8601String(),
            'items' => $this->whenLoaded('items', fn () => $this->items->map(fn ($item): array => [
                'id' => $item->id,
                'product_id' => $item->product_id,
                'batch_id' => $item->batch_id,
                'unit_name' => $item->unit_name,
                'quantity' => (string) $item->quantity,
                'base_quantity' => (string) $item->base_quantity,
                'unit_price' => $item->unit_price,
                'unit_cost' => $item->unit_cost,
                'discount_amount' => $item->discount_amount,
                'line_total' => $item->line_total,
            ])->values()),
            'payments' => $this->whenLoaded('payments', fn () => $this->payments->map(fn ($payment): array => [
                'id' => $payment->id,
                'method' => $payment->method,
                'provider' => $payment->provider,
                'amount' => $payment->amount,
                'paid_at' => $payment->paid_at?->utc()->toIso8601String(),
            ])->values()),
        ];
    }
}
