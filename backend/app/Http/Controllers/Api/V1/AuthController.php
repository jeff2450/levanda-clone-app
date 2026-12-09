<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\LoginRequest;
use App\Http\Resources\Api\V1\UserResource;
use App\Models\Device;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Hash;
use Illuminate\Validation\ValidationException;

class AuthController extends Controller
{
    public function login(LoginRequest $request): JsonResponse
    {
        $login = $request->string('login')->toString();

        $user = User::query()
            ->where('active', true)
            ->where(function ($query) use ($login): void {
                $query->where('email', $login)
                    ->orWhere('phone', $login);
            })
            ->first();

        if (! $user || ! Hash::check($request->string('password')->toString(), $user->password)) {
            throw ValidationException::withMessages([
                'login' => ['The provided credentials are incorrect.'],
            ]);
        }

        $device = null;
        if ($request->filled('device_code') && $request->filled('shop_id')) {
            $shopId = $request->integer('shop_id');
            if (! $user->hasShopAccess($shopId)) {
                abort(403, 'You do not have access to this shop.');
            }

            $device = Device::query()
                ->where('shop_id', $shopId)
                ->where('device_code', $request->string('device_code')->toString())
                ->where('active', true)
                ->first();
        }

        $user->load(['shops' => fn ($query) => $query->where('shops.active', true)->wherePivot('active', true)]);

        $tokenName = $device ? "device:{$device->device_code}" : 'api-token';
        $token = $user->createToken($tokenName)->plainTextToken;

        return response()->json([
            'token' => $token,
            'user' => new UserResource($user),
            'device' => $device ? [
                'id' => $device->id,
                'shop_id' => $device->shop_id,
                'device_code' => $device->device_code,
                'name' => $device->name,
                'last_cursor' => $device->last_cursor,
            ] : null,
        ]);
    }

    public function logout(Request $request): JsonResponse
    {
        $request->user()?->currentAccessToken()?->delete();

        return response()->json(['message' => 'Logged out.']);
    }

    public function me(Request $request): UserResource
    {
        $user = $request->user();
        $user->load(['shops' => fn ($query) => $query->where('shops.active', true)->wherePivot('active', true)]);

        return new UserResource($user);
    }
}
