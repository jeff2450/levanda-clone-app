<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\StoreProductRequest;
use App\Http\Requests\Api\V1\UpdateProductRequest;
use App\Http\Resources\Api\V1\ProductResource;
use App\Models\Product;
use App\Models\Shop;
use App\Services\ProductService;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class ProductController extends Controller
{
    public function __construct(
        private readonly ProductService $productService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [Product::class, $shop]);

        $search = trim((string) $request->query('q', ''));

        $query = Product::query()
            ->with('units')
            ->where('shop_id', $shop->id);

        if ($search !== '') {
            $query->where(function ($q) use ($search): void {
                $q->where('name', 'like', "%{$search}%")
                    ->orWhere('sku', 'like', "%{$search}%")
                    ->orWhere('barcode', $search);
            });
        }

        if ($request->has('active')) {
            $query->where('active', $request->boolean('active'));
        }

        return ProductResource::collection(
            $query->orderBy('name')->paginate($request->integer('per_page', 50))
        );
    }

    public function store(StoreProductRequest $request): ProductResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('create', [Product::class, $shop]);

        $product = $this->productService->create(
            shopId: $shop->id,
            userId: (int) $request->user()->id,
            data: $request->validated(),
        );

        return new ProductResource($product);
    }

    public function show(Product $product): ProductResource
    {
        Gate::authorize('view', $product);

        return new ProductResource($product->load('units'));
    }

    public function update(UpdateProductRequest $request, Product $product): ProductResource
    {
        Gate::authorize('update', $product);

        $updated = $this->productService->update(
            product: $product,
            userId: (int) $request->user()->id,
            data: $request->validated(),
        );

        return new ProductResource($updated);
    }
}
