<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class UpdateProductRequest extends FormRequest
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
            'category_id' => ['nullable', 'uuid', 'exists:categories,id'],
            'name' => ['sometimes', 'string', 'max:255'],
            'sku' => ['sometimes', 'string', 'max:64'],
            'barcode' => ['nullable', 'string', 'max:64'],
            'base_unit' => ['sometimes', 'string', 'max:32'],
            'cost_price' => ['sometimes', 'integer', 'min:0'],
            'retail_price' => ['sometimes', 'integer', 'min:0'],
            'wholesale_price' => ['sometimes', 'integer', 'min:0'],
            'low_stock_threshold' => ['sometimes', 'numeric', 'min:0'],
            'is_prescription_only' => ['sometimes', 'boolean'],
            'is_controlled' => ['sometimes', 'boolean'],
            'active' => ['sometimes', 'boolean'],
            'units' => ['sometimes', 'array'],
            'units.*.unit_name' => ['required_with:units', 'string', 'max:32'],
            'units.*.conversion_factor' => ['required_with:units', 'numeric', 'gt:0'],
            'units.*.retail_price' => ['nullable', 'integer', 'min:0'],
            'units.*.wholesale_price' => ['nullable', 'integer', 'min:0'],
            'units.*.is_default_sell_unit' => ['sometimes', 'boolean'],
        ];
    }
}
