<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\StockInRequest;
use App\Http\Resources\Api\V1\StockLevelResource;
use App\Http\Resources\Api\V1\StockMovementResource;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Services\StockService;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class StockController extends Controller
{
    public function __construct(
        private readonly StockService $stockService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [StockLevel::class, $shop]);

        $levels = StockLevel::query()
            ->where('shop_id', $shop->id)
            ->orderBy('product_id')
            ->paginate($request->integer('per_page', 100));

        return StockLevelResource::collection($levels);
    }

    public function stockIn(StockInRequest $request): StockMovementResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('stockIn', [StockLevel::class, $shop]);

        $movement = $this->stockService->recordStockIn(
            shopId: $shop->id,
            userId: (int) $request->user()->id,
            data: $request->validated(),
        );

        return new StockMovementResource($movement);
    }
}
