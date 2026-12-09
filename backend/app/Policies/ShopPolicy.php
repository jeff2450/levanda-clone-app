<?php

namespace App\Policies;

use App\Models\Shop;
use App\Models\User;

class ShopPolicy
{
    public function view(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function viewReports(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canViewReports() ?? false;
    }
}
