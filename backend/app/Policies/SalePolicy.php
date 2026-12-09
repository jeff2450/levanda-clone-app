<?php

namespace App\Policies;

use App\Models\Sale;
use App\Models\Shop;
use App\Models\User;

class SalePolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function view(User $user, Sale $sale): bool
    {
        return $user->hasShopAccess($sale->shop_id);
    }

    public function create(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canRecordSale() ?? false;
    }

    public function void(User $user, Sale $sale): bool
    {
        return $user->roleForShop($sale->shop_id)?->canVoidSale() ?? false;
    }
}
