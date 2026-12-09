<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\StoreSaleRequest;
use App\Http\Requests\Api\V1\VoidSaleRequest;
use App\Http\Resources\Api\V1\SaleResource;
use App\Models\Sale;
use App\Models\Shop;
use App\Services\SaleService;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class SaleController extends Controller
{
    public function __construct(
        private readonly SaleService $saleService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [Sale::class, $shop]);

        $sales = Sale::query()
            ->with(['items', 'payments'])
            ->where('shop_id', $shop->id)
            ->orderByDesc('sold_at')
            ->paginate($request->integer('per_page', 50));

        return SaleResource::collection($sales);
    }

    public function store(StoreSaleRequest $request): SaleResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('create', [Sale::class, $shop]);

        $sale = $this->saleService->recordSale(
            shop: $shop,
            cashier: $request->user(),
            data: $request->validated(),
            fromOfflineSync: false,
        );

        return new SaleResource($sale);
    }

    public function void(VoidSaleRequest $request, Sale $sale): SaleResource
    {
        Gate::authorize('void', $sale);

        $reversal = $this->saleService->voidSale(
            originalSale: $sale,
            actor: $request->user(),
            reason: $request->string('reason')->toString(),
            reversalSaleId: $request->filled('reversal_sale_id') ? $request->string('reversal_sale_id')->toString() : null,
        );

        return new SaleResource($reversal);
    }
}
