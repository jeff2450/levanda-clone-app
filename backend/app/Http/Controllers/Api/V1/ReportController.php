<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\Shop;
use App\Services\ReportService;
use Carbon\CarbonImmutable;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Response;
use Illuminate\Support\Facades\Gate;

class ReportController extends Controller
{
    public function __construct(
        private readonly ReportService $reportService,
    ) {}

    public function daily(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'shop_id' => ['required', 'integer', 'exists:shops,id'],
            'date' => ['sometimes', 'date_format:Y-m-d'],
        ]);

        $shop = Shop::query()->findOrFail((int) $validated['shop_id']);
        Gate::authorize('viewReports', $shop);

        $dateYmd = $validated['date'] ?? CarbonImmutable::now($shop->timezone ?: 'Africa/Dar_es_Salaam')->format('Y-m-d');

        return response()->json([
            'data' => $this->reportService->dailyReport($shop, $dateYmd),
        ]);
    }

    public function exportCsv(Request $request): Response
    {
        $validated = $request->validate([
            'shop_id' => ['required', 'integer', 'exists:shops,id'],
            'date' => ['sometimes', 'date_format:Y-m-d'],
        ]);

        $shop = Shop::query()->findOrFail((int) $validated['shop_id']);
        Gate::authorize('viewReports', $shop);

        $dateYmd = $validated['date'] ?? CarbonImmutable::now($shop->timezone ?: 'Africa/Dar_es_Salaam')->format('Y-m-d');
        $r = $this->reportService->dailyReport($shop, $dateYmd);

        $csv = implode("\n", [
            'shop_code,date,gross_sales_tzs,voids_total_tzs,net_sales_tzs,cogs_tzs,gross_profit_tzs,expenses_total_tzs,net_profit_tzs,cash_collected_tzs,mobile_money_collected_tzs,credit_given_tzs,credit_collected_tzs,sales_count,void_count',
            "{$r['shop_code']},{$r['date']},{$r['gross_sales']},{$r['voids_total']},{$r['net_sales']},{$r['cogs']},{$r['gross_profit']},{$r['expenses_total']},{$r['net_profit']},{$r['cash_collected']},{$r['mobile_money_collected']},{$r['credit_given']},{$r['credit_collected']},{$r['sales_count']},{$r['void_count']}",
        ])."\n";

        return response($csv, 200, [
            'Content-Type' => 'text/csv; charset=UTF-8',
            'Content-Disposition' => "attachment; filename=\"daily-report-{$r['shop_code']}-{$r['date']}.csv\"",
        ]);
    }
}
