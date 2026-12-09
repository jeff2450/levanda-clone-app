<?php

namespace App\Services;

use App\Models\CreditEntry;
use App\Models\Expense;
use App\Models\Payment;
use App\Models\Sale;
use App\Models\Shop;
use Carbon\CarbonImmutable;

class ReportService
{
    /**
     * @return array<string, mixed>
     */
    public function dailyReport(Shop $shop, string $dateYmd): array
    {
        $tz = $shop->timezone ?: 'Africa/Dar_es_Salaam';
        $localStart = CarbonImmutable::createFromFormat('Y-m-d', $dateYmd, $tz)->startOfDay();
        $localEnd = $localStart->endOfDay();
        $startUtc = $localStart->utc();
        $endUtc = $localEnd->utc();

        $sales = Sale::query()
            ->with(['items', 'cashier'])
            ->where('shop_id', $shop->id)
            ->whereBetween('sold_at', [$startUtc, $endUtc])
            ->get();

        $grossSales = 0;
        $voidsTotal = 0;
        $cogs = 0;
        $salesCount = 0;
        $voidCount = 0;
        $cashierMap = [];

        $voidedOriginals = Sale::query()
            ->with('items')
            ->whereIn('id', $sales->where('status', 'void_reversal')->pluck('voided_sale_id')->filter())
            ->get()
            ->keyBy('id');

        foreach ($sales as $sale) {
            $cashierId = (int) $sale->cashier_id;
            if (! isset($cashierMap[$cashierId])) {
                $cashierMap[$cashierId] = [
                    'cashier_id' => $cashierId,
                    'cashier_name' => $sale->cashier?->name ?? "User #{$cashierId}",
                    'net_sales' => 0,
                    'sales_count' => 0,
                ];
            }

            if ($sale->status === 'completed') {
                $grossSales += (int) $sale->total_amount;
                $salesCount++;
                $cashierMap[$cashierId]['sales_count']++;
                foreach ($sale->items as $item) {
                    $cogs += (int) round(((float) $item->base_quantity) * (int) $item->unit_cost);
                }
            } elseif ($sale->status === 'void_reversal') {
                $voidsTotal += abs((int) $sale->total_amount);
                $voidCount++;
                $original = $voidedOriginals->get($sale->voided_sale_id);
                if ($original) {
                    foreach ($original->items as $item) {
                        $cogs -= (int) round(((float) $item->base_quantity) * (int) $item->unit_cost);
                    }
                }
            }

            $cashierMap[$cashierId]['net_sales'] += (int) $sale->total_amount;
        }

        $netSales = $grossSales - $voidsTotal;
        $grossProfit = $netSales - $cogs;

        $expensesTotal = (int) Expense::query()
            ->where('shop_id', $shop->id)
            ->whereBetween('spent_at', [$startUtc, $endUtc])
            ->sum('amount');

        $netProfit = $grossProfit - $expensesTotal;

        $payments = Payment::query()
            ->where('shop_id', $shop->id)
            ->whereBetween('paid_at', [$startUtc, $endUtc])
            ->get();

        $cashCollected = (int) $payments->where('method', 'cash')->sum('amount');
        $mobileMoneyCollected = (int) $payments->where('method', 'mobile_money')->sum('amount');

        $creditEntries = CreditEntry::query()
            ->where('shop_id', $shop->id)
            ->whereBetween('created_at', [$startUtc, $endUtc])
            ->get();

        $creditGiven = (int) $creditEntries->whereIn('entry_type', ['charge', 'adjustment'])->sum('amount');
        $creditCollected = abs((int) $creditEntries->where('entry_type', 'payment')->sum('amount'));

        return [
            'shop_id' => $shop->id,
            'shop_code' => $shop->code,
            'date' => $dateYmd,
            'timezone' => $tz,
            'gross_sales' => $grossSales,
            'voids_total' => $voidsTotal,
            'net_sales' => $netSales,
            'cogs' => $cogs,
            'gross_profit' => $grossProfit,
            'expenses_total' => $expensesTotal,
            'net_profit' => $netProfit,
            'cash_collected' => $cashCollected,
            'mobile_money_collected' => $mobileMoneyCollected,
            'credit_given' => $creditGiven,
            'credit_collected' => $creditCollected,
            'sales_count' => $salesCount,
            'void_count' => $voidCount,
            'cashier_totals' => array_values($cashierMap),
        ];
    }
}
