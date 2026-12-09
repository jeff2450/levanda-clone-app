<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\Batch;
use App\Models\DispensingLog;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Services\PharmacyService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

class PharmacyController extends Controller
{
    public function __construct(
        private readonly PharmacyService $pharmacyService,
    ) {}

    public function batches(Request $request): JsonResponse
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        if (! $request->user()->hasShopAccess($shop->id)) {
            abort(403, 'You do not have access to this shop.');
        }

        $batches = Batch::query()
            ->where('shop_id', $shop->id)
            ->where('active', true)
            ->orderBy('expiry_date')
            ->get();

        $levels = StockLevel::query()
            ->where('shop_id', $shop->id)
            ->whereNotNull('batch_id')
            ->pluck('quantity', 'batch_id');

        return response()->json([
            'data' => $batches->map(fn (Batch $b): array => [
                'id' => $b->id,
                'shop_id' => $b->shop_id,
                'product_id' => $b->product_id,
                'batch_number' => $b->batch_number,
                'expiry_date' => $b->expiry_date->format('Y-m-d'),
                'cost_price' => $b->cost_price,
                'quantity' => (string) ($levels->get($b->id) ?? '0.000'),
            ])->values(),
        ]);
    }

    public function expiring(Request $request): JsonResponse
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        if (! $request->user()->hasShopAccess($shop->id)) {
            abort(403, 'You do not have access to this shop.');
        }

        $days = $request->integer('days', 90);

        return response()->json([
            'data' => $this->pharmacyService->expiringBatches($shop, $days),
        ]);
    }

    public function dispensingLogs(Request $request): JsonResponse
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        $role = $request->user()->roleForShop($shop->id);
        if ($role === null || ! ($role->canDispenseRestricted() || $role->canViewReports())) {
            abort(403, 'Forbidden.');
        }

        $logs = DispensingLog::query()
            ->with(['product', 'batch', 'pharmacist'])
            ->where('shop_id', $shop->id)
            ->orderByDesc('dispensed_at')
            ->paginate($request->integer('per_page', 50));

        return response()->json($logs);
    }
}
