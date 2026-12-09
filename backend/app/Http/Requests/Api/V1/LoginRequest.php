<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class LoginRequest extends FormRequest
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
            'login' => ['required', 'string'], // email or phone
            'password' => ['required', 'string'],
            'device_code' => ['nullable', 'string', 'max:16'],
            'shop_id' => ['nullable', 'integer', 'exists:shops,id'],
        ];
    }
}
