<?php

namespace App\Http\Requests\Api\V1;

use Illuminate\Foundation\Http\FormRequest;

class SyncPushRequest extends FormRequest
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
            'shop_id' => ['required', 'integer', 'exists:shops,id'],
            'device_code' => ['required', 'string', 'max:16'],
            'mutations' => ['required', 'array', 'max:200'],
            'mutations.*.id' => ['required', 'uuid'],
            'mutations.*.entity_type' => ['required', 'string', 'max:64'],
            'mutations.*.entity_id' => ['required', 'string', 'max:64'],
            'mutations.*.action' => ['required', 'string', 'in:upsert,deactivate'],
            'mutations.*.payload' => ['required', 'array'],
        ];
    }
}
