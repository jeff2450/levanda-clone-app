<?php

use App\Http\Controllers\Api\V1\AuditLogController;
use App\Http\Controllers\Api\V1\AuthController;
use App\Http\Controllers\Api\V1\CategoryController;
use App\Http\Controllers\Api\V1\CustomerController;
use App\Http\Controllers\Api\V1\ExpenseController;
use App\Http\Controllers\Api\V1\OwnerController;
use App\Http\Controllers\Api\V1\PharmacyController;
use App\Http\Controllers\Api\V1\ProductController;
use App\Http\Controllers\Api\V1\ReportController;
use App\Http\Controllers\Api\V1\SaleController;
use App\Http\Controllers\Api\V1\ShopController;
use App\Http\Controllers\Api\V1\StockController;
use App\Http\Controllers\Api\V1\StocktakeController;
use App\Http\Controllers\Api\V1\SyncController;
use Illuminate\Support\Facades\Route;

Route::prefix('v1')->group(function (): void {
    Route::post('/auth/login', [AuthController::class, 'login'])->middleware('throttle:10,1');

    Route::middleware('auth:sanctum')->group(function (): void {
        Route::post('/auth/logout', [AuthController::class, 'logout']);
        Route::get('/auth/me', [AuthController::class, 'me']);

        Route::get('/shops', [ShopController::class, 'index']);

        Route::get('/categories', [CategoryController::class, 'index']);
        Route::post('/categories', [CategoryController::class, 'store']);
        Route::patch('/categories/{category}', [CategoryController::class, 'update']);

        Route::get('/products', [ProductController::class, 'index']);
        Route::post('/products', [ProductController::class, 'store']);
        Route::get('/products/{product}', [ProductController::class, 'show']);
        Route::patch('/products/{product}', [ProductController::class, 'update']);

        Route::get('/stock', [StockController::class, 'index']);
        Route::post('/stock-in', [StockController::class, 'stockIn']);
        Route::post('/stocktakes', [StocktakeController::class, 'store']);

        Route::get('/batches', [PharmacyController::class, 'batches']);
        Route::get('/pharmacy/expiring', [PharmacyController::class, 'expiring']);
        Route::get('/pharmacy/dispensing-logs', [PharmacyController::class, 'dispensingLogs']);

        Route::get('/sales', [SaleController::class, 'index']);
        Route::post('/sales', [SaleController::class, 'store']);
        Route::post('/sales/{sale}/void', [SaleController::class, 'void']);

        Route::get('/customers', [CustomerController::class, 'index']);
        Route::post('/customers', [CustomerController::class, 'store']);
        Route::get('/customers/overdue', [CustomerController::class, 'overdue']);
        Route::get('/customers/{customer}/statement', [CustomerController::class, 'statement']);
        Route::post('/customers/{customer}/payments', [CustomerController::class, 'recordPayment']);

        Route::get('/expenses', [ExpenseController::class, 'index']);
        Route::post('/expenses', [ExpenseController::class, 'store']);

        Route::get('/reports/daily', [ReportController::class, 'daily']);
        Route::get('/reports/export/csv', [ReportController::class, 'exportCsv']);
        Route::get('/audit-logs', [AuditLogController::class, 'index']);

        Route::prefix('owner')->group(function (): void {
            Route::get('/dashboard', [OwnerController::class, 'dashboard']);
            Route::get('/notifications', [OwnerController::class, 'notifications']);
            Route::post('/notifications/{notification}/read', [OwnerController::class, 'markRead']);
            Route::get('/notification-settings', [OwnerController::class, 'getSettings']);
            Route::put('/notification-settings', [OwnerController::class, 'updateSettings']);
            Route::post('/device-tokens', [OwnerController::class, 'registerDeviceToken']);
        });

        Route::post('/sync/push', [SyncController::class, 'push']);
        Route::get('/sync/pull', [SyncController::class, 'pull']);
    });
});
