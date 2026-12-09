<?php

namespace App\Console\Commands;

use Illuminate\Console\Command;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\File;

class BackupDatabaseCommand extends Command
{
    protected $signature = 'shop:backup';

    protected $description = 'Export a timestamped backup snapshot to storage/app/backups';

    public function handle(): int
    {
        $backupDir = storage_path('app/backups');
        File::ensureDirectoryExists($backupDir);

        $timestamp = now()->utc()->format('Ymd-His');
        $connection = config('database.default');

        if ($connection === 'sqlite') {
            $dbPath = config('database.connections.sqlite.database');
            if ($dbPath && File::exists($dbPath)) {
                $target = "{$backupDir}/sqlite-{$timestamp}.sqlite";
                File::copy($dbPath, $target);
                $this->info("SQLite backup saved to {$target}");

                return self::SUCCESS;
            }
        }

        $tables = ['shops', 'users', 'products', 'batches', 'stock_movements', 'customers', 'credit_entries', 'sales', 'sale_items', 'payments', 'expenses', 'audit_logs'];
        $snapshot = [];
        foreach ($tables as $table) {
            if (DB::getSchemaBuilder()->hasTable($table)) {
                $snapshot[$table] = DB::table($table)->get()->all();
            }
        }

        $target = "{$backupDir}/snapshot-{$timestamp}.json";
        File::put($target, json_encode($snapshot, JSON_PRETTY_PRINT));
        $this->info("JSON backup snapshot saved to {$target}");

        return self::SUCCESS;
    }
}
