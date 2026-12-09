<?php

namespace App\Services;

use App\Models\DailySummary;
use App\Models\Product;
use App\Models\Shop;
use App\Models\StockLevel;
use Carbon\CarbonImmutable;

class DailySummaryService
{
    public function __construct(
        private readonly ReportService $reportService,
        private readonly PharmacyService $pharmacyService,
        private readonly OwnerNotificationService $notificationService,
    ) {}

    public function generateAndNotifyForShop(Shop $shop, ?string $dateYmd = null): DailySummary
    {
        $tz = $shop->timezone ?: 'Africa/Dar_es_Salaam';
        $date = $dateYmd ?? CarbonImmutable::now($tz)->format('Y-m-d');

        $existing = DailySummary::query()
            ->where('shop_id', $shop->id)
            ->whereDate('summary_date', $date)
            ->first();
        if ($existing) {
            return $existing;
        }

        $report = $this->reportService->dailyReport($shop, $date);

        $lowStockCount = 0;
        $products = Product::query()
            ->where('shop_id', $shop->id)
            ->where('active', true)
            ->where('low_stock_threshold', '>', 0)
            ->get();

        $totalsByProduct = StockLevel::query()
            ->where('shop_id', $shop->id)
            ->selectRaw('product_id, SUM(quantity) as total_qty')
            ->groupBy('product_id')
            ->pluck('total_qty', 'product_id');

        foreach ($products as $product) {
            $qty = (float) ($totalsByProduct->get($product->id) ?? 0);
            if ($qty <= (float) $product->low_stock_threshold) {
                $lowStockCount++;
            }
        }

        $nearExpiryCount = $shop->shop_type === 'pharmacy'
            ? count($this->pharmacyService->expiringBatches($shop, 30))
            : 0;

        $summary = DailySummary::query()->create([
            'shop_id' => $shop->id,
            'summary_date' => $date,
            'net_sales' => $report['net_sales'],
            'net_profit' => $report['net_profit'],
            'credit_given' => $report['credit_given'],
            'low_stock_count' => $lowStockCount,
            'near_expiry_count' => $nearExpiryCount,
            'payload' => $report,
            'created_at' => now()->utc(),
        ]);

        $this->notificationService->notifyShopOwners(
            shop: $shop,
            type: 'daily_summary',
            title: "{$shop->name} — Daily Summary ({$date})",
            body: "Sales: {$report['net_sales']} TZS | Profit: {$report['net_profit']} TZS | Credit: {$report['credit_given']} TZS | Low stock: {$lowStockCount}",
            payload: [
                'summary_date' => $date,
                'net_sales' => $report['net_sales'],
                'net_profit' => $report['net_profit'],
                'low_stock_count' => $lowStockCount,
                'near_expiry_count' => $nearExpiryCount,
            ],
        );

        return $summary;
    }
}
