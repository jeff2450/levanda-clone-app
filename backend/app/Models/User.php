<?php

namespace App\Models;

use App\Enums\ShopRole;
use Database\Factories\UserFactory;
use Illuminate\Database\Eloquent\Attributes\Fillable;
use Illuminate\Database\Eloquent\Attributes\Hidden;
use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Notifications\Notifiable;
use Laravel\Sanctum\HasApiTokens;

#[Fillable(['name', 'email', 'phone', 'password', 'active'])]
#[Hidden(['password', 'remember_token'])]
class User extends Authenticatable
{
    /** @use HasFactory<UserFactory> */
    use HasApiTokens, HasFactory, Notifiable;

    protected function casts(): array
    {
        return [
            'email_verified_at' => 'datetime',
            'password' => 'hashed',
            'active' => 'boolean',
        ];
    }

    public function shops(): BelongsToMany
    {
        return $this->belongsToMany(Shop::class, 'shop_user')
            ->withPivot(['role', 'active'])
            ->withTimestamps();
    }

    public function roleForShop(int $shopId): ?ShopRole
    {
        $shop = $this->shops()
            ->where('shops.id', $shopId)
            ->where('shops.active', true)
            ->wherePivot('active', true)
            ->first();

        if (! $shop) {
            return null;
        }

        return ShopRole::tryFrom((string) $shop->pivot->role);
    }

    public function hasShopAccess(int $shopId): bool
    {
        return $this->roleForShop($shopId) !== null;
    }
}
