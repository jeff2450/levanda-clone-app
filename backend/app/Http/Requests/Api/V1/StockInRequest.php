<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class StockInRequest extends FormRequest
{
    public function authorize(): bool
    {
        return true;
    }

    /**
     * @return array<string, mixed>
     */
    public function rules(): array
    {
        return [
            'id' => ['nullable', 'uuid'],
            'shop_id' => ['required', 'integer', 'exists:shops,id'],
            'product_id' => ['required', 'uuid', 'exists:products,id'],
            'batch_id' => ['nullable', 'uuid'],
            'batch_number' => ['nullable', 'string', 'max:64'],
            'expiry_date' => ['nullable', 'date_format:Y-m-d'],
            'quantity' => ['required', 'numeric', 'gt:0'],
            'unit_cost' => ['nullable', 'integer', 'min:0'],
            'supplier_name' => ['nullable', 'string', 'max:255'],
            'reason' => ['nullable', 'string', 'max:255'],
        ];
    }
}
