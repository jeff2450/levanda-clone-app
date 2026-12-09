<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\StoreCategoryRequest;
use App\Http\Requests\Api\V1\UpdateCategoryRequest;
use App\Http\Resources\Api\V1\CategoryResource;
use App\Models\Category;
use App\Models\Shop;
use App\Services\SyncLogService;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class CategoryController extends Controller
{
    public function __construct(
        private readonly SyncLogService $syncLogService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shopId = $request->integer('shop_id');
        $shop = Shop::query()->findOrFail($shopId);
        Gate::authorize('viewAny', [Category::class, $shop]);

        $categories = Category::query()
            ->where('shop_id', $shop->id)
            ->orderBy('name')
            ->paginate($request->integer('per_page', 50));

        return CategoryResource::collection($categories);
    }

    public function store(StoreCategoryRequest $request): CategoryResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('create', [Category::class, $shop]);

        $category = Category::query()->create($request->validated());

        $this->syncLogService->recordChange(
            shopId: $shop->id,
            entityType: 'category',
            entityId: $category->id,
            action: 'upsert',
            payload: $category->toArray(),
        );

        return new CategoryResource($category);
    }

    public function update(UpdateCategoryRequest $request, Category $category): CategoryResource
    {
        Gate::authorize('update', $category);

        $category->fill($request->validated());
        $category->save();

        $this->syncLogService->recordChange(
            shopId: $category->shop_id,
            entityType: 'category',
            entityId: $category->id,
            action: $category->active ? 'upsert' : 'deactivate',
            payload: $category->toArray(),
        );

        return new CategoryResource($category);
    }
}
