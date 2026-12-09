<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\Shop;
use App\Services\StocktakeService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

class StocktakeController extends Controller
{
    public function __construct(
        private readonly StocktakeService $stocktakeService,
    ) {}

    public function store(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'shop_id' => ['required', 'integer', 'exists:shops,id'],
            'note' => ['nullable', 'string', 'max:255'],
            'items' => ['required', 'array', 'min:1'],
            'items.*.product_id' => ['required', 'uuid', 'exists:products,id'],
            'items.*.batch_id' => ['nullable', 'uuid'],
            'items.*.counted_quantity' => ['required', 'numeric', 'min:0'],
        ]);

        $shop = Shop::query()->findOrFail((int) $validated['shop_id']);
        $role = $request->user()->roleForShop($shop->id);
        if ($role === null || ! $role->canManageStock()) {
            abort(403, 'Forbidden.');
        }

        $stocktake = $this->stocktakeService->recordStocktake(
            shopId: $shop->id,
            userId: (int) $request->user()->id,
            items: $validated['items'],
            note: $validated['note'] ?? null,
        );

        return response()->json(['data' => $stocktake], 201);
    }
}
