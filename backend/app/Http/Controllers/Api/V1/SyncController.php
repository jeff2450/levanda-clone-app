<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\SyncPullRequest;
use App\Http\Requests\Api\V1\SyncPushRequest;
use App\Services\SyncLogService;
use App\Services\SyncPushService;
use Illuminate\Http\JsonResponse;

class SyncController extends Controller
{
    public function __construct(
        private readonly SyncPushService $syncPushService,
        private readonly SyncLogService $syncLogService,
    ) {}

    public function push(SyncPushRequest $request): JsonResponse
    {
        $shopId = $request->integer('shop_id');
        if (! $request->user()->hasShopAccess($shopId)) {
            abort(403, 'You do not have access to this shop.');
        }

        $result = $this->syncPushService->processBatch(
            shopId: $shopId,
            deviceCode: $request->string('device_code')->toString(),
            user: $request->user(),
            mutations: $request->validated('mutations'),
        );

        return response()->json($result);
    }

    public function pull(SyncPullRequest $request): JsonResponse
    {
        $shopId = $request->integer('shop_id');
        if (! $request->user()->hasShopAccess($shopId)) {
            abort(403, 'You do not have access to this shop.');
        }

        $result = $this->syncLogService->pull(
            shopId: $shopId,
            afterCursor: $request->integer('cursor', 0),
            limit: $request->integer('limit', 100),
            deviceCode: $request->filled('device_code') ? $request->string('device_code')->toString() : null,
        );

        return response()->json($result);
    }
}
