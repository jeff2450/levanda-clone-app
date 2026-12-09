<?php

namespace App\Http\Controllers\Api\V1;

use App\Enums\ShopRole;
use App\Http\Controllers\Controller;
use App\Models\CreditEntry;
use App\Models\Device;
use App\Models\DeviceToken;
use App\Models\OwnerNotification;
use App\Models\Product;
use App\Models\Shop;
use App\Models\StockLevel;
use App\Services\OwnerNotificationService;
use App\Services\PharmacyService;
use App\Services\ReportService;
use Carbon\CarbonImmutable;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

class OwnerController extends Controller
{
    public function __construct(
        private readonly ReportService $reportService,
        private readonly PharmacyService $pharmacyService,
        private readonly OwnerNotificationService $notificationService,
    ) {}

    public function dashboard(Request $request): JsonResponse
    {
        $user = $request->user();
        $ownerShops = $user->shops()
            ->where('shops.active', true)
            ->wherePivot('active', true)
            ->wherePivot('role', ShopRole::Owner->value)
            ->orderBy('shops.id')
            ->get();

        if ($ownerShops->isEmpty()) {
            abort(403, 'Owner role required.');
        }

        $filterShopId = $request->filled('shop_id') ? $request->integer('shop_id') : null;
        if ($filterShopId !== null && ! $ownerShops->contains('id', $filterShopId)) {
            abort(403, 'You do not own this shop.');
        }

        $shopsToAggregate = $filterShopId !== null
            ? $ownerShops->where('id', $filterShopId)->values()
            : $ownerShops;

        $dateYmd = $request->query('date')
            ?: CarbonImmutable::now('Africa/Dar_es_Salaam')->format('Y-m-d');

        $shopSummaries = [];
        $combinedNetSales = 0;
        $combinedNetProfit = 0;
        $combinedCreditOutstanding = 0;
        $combinedLowStock = 0;
        $combinedNearExpiry = 0;

        foreach ($shopsToAggregate as $shop) {
            /** @var Shop $shop */
            $report = $this->reportService->dailyReport($shop, $dateYmd);

            $lastSyncAt = Device::query()
                ->where('shop_id', $shop->id)
                ->whereNotNull('last_sync_at')
                ->max('last_sync_at');

            $creditOutstanding = (int) CreditEntry::query()
                ->where('shop_id', $shop->id)
                ->sum('amount');

            $totalsByProduct = StockLevel::query()
                ->where('shop_id', $shop->id)
                ->selectRaw('product_id, SUM(quantity) as total_qty')
                ->groupBy('product_id')
                ->pluck('total_qty', 'product_id');

            $lowStockCount = 0;
            $products = Product::query()
                ->where('shop_id', $shop->id)
                ->where('active', true)
                ->where('low_stock_threshold', '>', 0)
                ->get();

            foreach ($products as $p) {
                $qty = (float) ($totalsByProduct->get($p->id) ?? 0);
                if ($qty <= (float) $p->low_stock_threshold) {
                    $lowStockCount++;
                }
            }

            $nearExpiryCount = $shop->shop_type === 'pharmacy'
                ? count($this->pharmacyService->expiringBatches($shop, 30))
                : 0;

            $combinedNetSales += $report['net_sales'];
            $combinedNetProfit += $report['net_profit'];
            $combinedCreditOutstanding += max(0, $creditOutstanding);
            $combinedLowStock += $lowStockCount;
            $combinedNearExpiry += $nearExpiryCount;

            $shopSummaries[] = [
                'shop_id' => $shop->id,
                'shop_code' => $shop->code,
                'shop_name' => $shop->name,
                'shop_type' => $shop->shop_type,
                'last_sync_at' => $lastSyncAt ? CarbonImmutable::parse($lastSyncAt)->utc()->toIso8601String() : null,
                'net_sales' => $report['net_sales'],
                'net_profit' => $report['net_profit'],
                'expenses_total' => $report['expenses_total'],
                'credit_outstanding' => max(0, $creditOutstanding),
                'low_stock_count' => $lowStockCount,
                'near_expiry_count' => $nearExpiryCount,
                'sales_count' => $report['sales_count'],
            ];
        }

        return response()->json([
            'date' => $dateYmd,
            'timezone' => 'Africa/Dar_es_Salaam',
            'combined' => [
                'net_sales' => $combinedNetSales,
                'net_profit' => $combinedNetProfit,
                'credit_outstanding' => $combinedCreditOutstanding,
                'low_stock_count' => $combinedLowStock,
                'near_expiry_count' => $combinedNearExpiry,
            ],
            'shops' => $shopSummaries,
        ]);
    }

    public function notifications(Request $request): JsonResponse
    {
        $items = OwnerNotification::query()
            ->where('user_id', $request->user()->id)
            ->orderByDesc('created_at')
            ->paginate($request->integer('per_page', 50));

        return response()->json($items);
    }

    public function markRead(Request $request, OwnerNotification $notification): JsonResponse
    {
        if ((int) $notification->user_id !== (int) $request->user()->id) {
            abort(403, 'Forbidden.');
        }

        if ($notification->read_at === null) {
            $notification->read_at = now()->utc();
            $notification->save();
        }

        return response()->json(['data' => $notification]);
    }

    public function getSettings(Request $request): JsonResponse
    {
        return response()->json([
            'data' => $this->notificationService->settingsForUser($request->user()),
        ]);
    }

    public function updateSettings(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'daily_summary_enabled' => ['sometimes', 'boolean'],
            'daily_summary_time' => ['sometimes', 'string', 'max:8'],
            'low_stock_enabled' => ['sometimes', 'boolean'],
            'near_expiry_enabled' => ['sometimes', 'boolean'],
            'near_expiry_days' => ['sometimes', 'integer', 'min:1', 'max:365'],
            'credit_alerts_enabled' => ['sometimes', 'boolean'],
            'void_refund_enabled' => ['sometimes', 'boolean'],
            'price_change_enabled' => ['sometimes', 'boolean'],
            'stock_adjustment_enabled' => ['sometimes', 'boolean'],
            'large_sale_enabled' => ['sometimes', 'boolean'],
            'large_sale_threshold' => ['sometimes', 'integer', 'min:1000'],
        ]);

        $settings = $this->notificationService->settingsForUser($request->user());
        $settings->fill($validated);
        $settings->save();

        return response()->json(['data' => $settings]);
    }

    public function registerDeviceToken(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'token' => ['required', 'string', 'max:512'],
            'platform' => ['sometimes', 'string', 'in:android'],
            'device_name' => ['nullable', 'string', 'max:128'],
        ]);

        $record = DeviceToken::query()->updateOrCreate(
            ['token' => $validated['token']],
            [
                'user_id' => $request->user()->id,
                'platform' => $validated['platform'] ?? 'android',
                'device_name' => $validated['device_name'] ?? null,
                'last_seen_at' => now()->utc(),
            ],
        );

        return response()->json(['data' => $record], 201);
    }
}
