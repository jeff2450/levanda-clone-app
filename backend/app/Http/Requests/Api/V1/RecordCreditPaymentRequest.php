<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class RecordCreditPaymentRequest extends FormRequest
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
            'payment_id' => ['nullable', 'uuid'],
            'method' => ['required', 'string', 'in:cash,mobile_money'],
            'provider' => ['nullable', 'string', 'max:32'],
            'amount' => ['required', 'integer', 'gt:0'],
            'reason' => ['nullable', 'string', 'max:255'],
            'paid_at' => ['sometimes', 'date'],
        ];
    }
}
