<?php

namespace App\Policies;

use App\Models\Shop;
use App\Models\User;

class StockLevelPolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function stockIn(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canManageStock() ?? false;
    }
}
