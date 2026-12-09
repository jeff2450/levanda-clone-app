<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Resources\Api\V1\ShopResource;
use App\Models\Device;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;

class ShopController extends Controller
{
    public function index(Request $request): AnonymousResourceCollection
    {
        $shops = $request->user()
            ->shops()
            ->addSelect(['last_sync_at' => Device::query()
                ->selectRaw('MAX(last_sync_at)')
                ->whereColumn('devices.shop_id', 'shops.id')])
            ->where('shops.active', true)
            ->wherePivot('active', true)
            ->orderBy('shops.name')
            ->paginate($request->integer('per_page', 25));

        return ShopResource::collection($shops);
    }
}
