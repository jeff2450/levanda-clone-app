<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class StoreSaleRequest extends FormRequest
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
            'device_code' => ['required', 'string', 'max:16'],
            'customer_id' => ['nullable', 'uuid', 'exists:customers,id'],
            'receipt_number' => ['required', 'string', 'max:64'],
            'price_tier' => ['required', 'string', 'in:retail,wholesale'],
            'discount_amount' => ['sometimes', 'integer', 'min:0'],
            'sold_at' => ['sometimes', 'date'],
            'items' => ['required', 'array', 'min:1'],
            'items.*.id' => ['nullable', 'uuid'],
            'items.*.product_id' => ['required', 'uuid', 'exists:products,id'],
            'items.*.batch_id' => ['nullable', 'uuid'],
            'items.*.unit_name' => ['required', 'string', 'max:32'],
            'items.*.quantity' => ['required', 'numeric', 'gt:0'],
            'items.*.base_quantity' => ['required', 'numeric', 'gt:0'],
            'items.*.unit_price' => ['required', 'integer', 'min:0'],
            'items.*.unit_cost' => ['sometimes', 'integer', 'min:0'],
            'items.*.discount_amount' => ['sometimes', 'integer', 'min:0'],
            'items.*.line_total' => ['required', 'integer', 'min:0'],
            'items.*.patient_name' => ['nullable', 'string', 'max:255'],
            'items.*.prescriber_name' => ['nullable', 'string', 'max:255'],
            'items.*.prescription_ref' => ['nullable', 'string', 'max:64'],
            'items.*.dispensing_notes' => ['nullable', 'string', 'max:255'],
            'payments' => ['required', 'array', 'min:1'],
            'payments.*.id' => ['nullable', 'uuid'],
            'payments.*.method' => ['required', 'string', 'in:cash,mobile_money,credit'],
            'payments.*.provider' => ['nullable', 'string', 'max:32'],
            'payments.*.amount' => ['required', 'integer', 'gt:0'],
            'dispensing_logs' => ['sometimes', 'array'],
            'dispensing_logs.*.id' => ['nullable', 'uuid'],
            'dispensing_logs.*.product_id' => ['required', 'uuid', 'exists:products,id'],
            'dispensing_logs.*.batch_id' => ['nullable', 'uuid'],
            'dispensing_logs.*.patient_note' => ['nullable', 'string', 'max:255'],
            'dispensing_logs.*.prescriber_note' => ['nullable', 'string', 'max:255'],
        ];
    }
}
