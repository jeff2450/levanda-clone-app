<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\AuditLog;
use App\Models\Shop;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Gate;

class AuditLogController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        $shop = Shop::query()->findOrFail($request->integer('shop_id'));
        Gate::authorize('viewReports', $shop);

        $logs = AuditLog::query()
            ->with('user:id,name,email')
            ->where('shop_id', $shop->id)
            ->orderByDesc('created_at')
            ->paginate($request->integer('per_page', 50));

        return response()->json($logs);
    }
}
