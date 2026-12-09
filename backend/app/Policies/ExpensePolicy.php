<?php

namespace App\Policies;

use App\Models\Shop;
use App\Models\User;

class ExpensePolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function create(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canRecordExpense() ?? false;
    }
}
