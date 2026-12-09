<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\StoreExpenseRequest;
use App\Http\Resources\Api\V1\ExpenseResource;
use App\Models\Expense;
use App\Models\Shop;
use App\Services\ExpenseService;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class ExpenseController extends Controller
{
    public function __construct(
        private readonly ExpenseService $expenseService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [Expense::class, $shop]);

        $expenses = Expense::query()
            ->where('shop_id', $shop->id)
            ->orderByDesc('spent_at')
            ->paginate($request->integer('per_page', 50));

        return ExpenseResource::collection($expenses);
    }

    public function store(StoreExpenseRequest $request): ExpenseResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('create', [Expense::class, $shop]);

        $expense = $this->expenseService->recordExpense(
            shopId: $shop->id,
            userId: (int) $request->user()->id,
            data: $request->validated(),
        );

        return new ExpenseResource($expense);
    }
}
