<?php

namespace App\Policies;

use App\Models\Product;
use App\Models\Shop;
use App\Models\User;

class ProductPolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function view(User $user, Product $product): bool
    {
        return $user->hasShopAccess($product->shop_id);
    }

    public function create(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canManageCatalog() ?? false;
    }

    public function update(User $user, Product $product): bool
    {
        return $user->roleForShop($product->shop_id)?->canManageCatalog() ?? false;
    }
}
