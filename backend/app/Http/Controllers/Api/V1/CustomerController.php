<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Http\Requests\Api\V1\RecordCreditPaymentRequest;
use App\Http\Requests\Api\V1\StoreCustomerRequest;
use App\Http\Resources\Api\V1\CustomerResource;
use App\Models\Customer;
use App\Models\Shop;
use App\Services\CreditService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class CustomerController extends Controller
{
    public function __construct(
        private readonly CreditService $creditService,
    ) {}

    public function index(Request $request): AnonymousResourceCollection
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [Customer::class, $shop]);

        $search = trim((string) $request->query('q', ''));
        $query = Customer::query()
            ->where('shop_id', $shop->id)
            ->withSum('creditEntries', 'amount');

        if ($search !== '') {
            $query->where(function ($q) use ($search): void {
                $q->where('name', 'like', "%{$search}%")
                    ->orWhere('phone', 'like', "%{$search}%");
            });
        }

        return CustomerResource::collection(
            $query->orderBy('name')->paginate($request->integer('per_page', 50))
        );
    }

    public function store(StoreCustomerRequest $request): CustomerResource
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('create', [Customer::class, $shop]);

        $customer = $this->creditService->createOrUpdateCustomer($shop->id, $request->validated());

        return new CustomerResource($customer);
    }

    public function statement(Customer $customer): JsonResponse
    {
        Gate::authorize('view', $customer);

        $data = $this->creditService->statement($customer);

        return response()->json([
            'customer' => new CustomerResource($data['customer']),
            'balance' => $data['balance'],
            'entries' => $data['entries'],
        ]);
    }

    public function recordPayment(RecordCreditPaymentRequest $request, Customer $customer): JsonResponse
    {
        Gate::authorize('recordPayment', $customer);

        $result = $this->creditService->recordCreditPayment(
            shopId: $customer->shop_id,
            customerId: $customer->id,
            userId: (int) $request->user()->id,
            data: $request->validated(),
        );

        return response()->json([
            'payment_id' => $result['payment']->id,
            'credit_entry_id' => $result['entry']->id,
            'balance' => $result['balance'],
        ], 201);
    }

    public function overdue(Request $request): JsonResponse
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewAny', [Customer::class, $shop]);

        $days = $request->integer('days', 30);

        return response()->json([
            'data' => $this->creditService->overdueList($shop->id, $days),
        ]);
    }
}
