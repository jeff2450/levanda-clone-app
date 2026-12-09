<?php

namespace App\Console\Commands;

use App\Models\Shop;
use App\Services\DailySummaryService;
use Illuminate\Console\Command;

class SendDailySummariesCommand extends Command
{
    protected $signature = 'shops:send-daily-summaries {--date=}';

    protected $description = 'Generate and queue daily sales summaries for active shops';

    public function handle(DailySummaryService $summaryService): int
    {
        $date = $this->option('date') ? (string) $this->option('date') : null;

        $shops = Shop::query()->where('active', true)->get();
        foreach ($shops as $shop) {
            $summary = $summaryService->generateAndNotifyForShop($shop, $date);
            $this->info("Generated summary for {$shop->code} ({$summary->summary_date->format('Y-m-d')})");
        }

        return self::SUCCESS;
    }
}
