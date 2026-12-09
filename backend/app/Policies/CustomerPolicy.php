<?php

namespace App\Policies;

use App\Models\Customer;
use App\Models\Shop;
use App\Models\User;

class CustomerPolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function view(User $user, Customer $customer): bool
    {
        return $user->hasShopAccess($customer->shop_id);
    }

    public function create(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function recordPayment(User $user, Customer $customer): bool
    {
        return $user->roleForShop($customer->shop_id)?->canRecordCreditPayment() ?? false;
    }
}
