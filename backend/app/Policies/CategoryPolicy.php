<?php

namespace App\Policies;

use App\Models\Category;
use App\Models\Shop;
use App\Models\User;

class CategoryPolicy
{
    public function viewAny(User $user, Shop $shop): bool
    {
        return $user->hasShopAccess($shop->id);
    }

    public function create(User $user, Shop $shop): bool
    {
        return $user->roleForShop($shop->id)?->canManageCatalog() ?? false;
    }

    public function update(User $user, Category $category): bool
    {
        return $user->roleForShop($category->shop_id)?->canManageCatalog() ?? false;
    }
}
