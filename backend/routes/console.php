<?php

use Illuminate\Foundation\Inspiring;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\Schedule;

Artisan::command('inspire', function (): void {
    $this->comment(Inspiring::quote());
})->purpose('Display an inspiring quote');

Schedule::command('shops:send-daily-summaries')->dailyAt('20:00')->timezone('Africa/Dar_es_Salaam');
Schedule::command('shop:backup')->dailyAt('02:00')->timezone('Africa/Dar_es_Salaam');
