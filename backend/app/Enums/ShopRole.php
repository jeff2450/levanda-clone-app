<?php

namespace App\Enums;

enum ShopRole: string
{
    case Owner = 'owner';
    case Manager = 'manager';
    case Cashier = 'cashier';
    case Pharmacist = 'pharmacist';

    public function canManageCatalog(): bool
    {
        return match ($this) {
            self::Owner, self::Manager, self::Pharmacist => true,
            self::Cashier => false,
        };
    }

    public function canManagePrices(): bool
    {
        return match ($this) {
            self::Owner, self::Manager => true,
            self::Cashier, self::Pharmacist => false,
        };
    }

    public function canManageStock(): bool
    {
        return match ($this) {
            self::Owner, self::Manager, self::Pharmacist => true,
            self::Cashier => false,
        };
    }

    public function canRecordSale(): bool
    {
        return true;
    }

    public function canGiveDiscount(): bool
    {
        return match ($this) {
            self::Owner, self::Manager => true,
            self::Cashier, self::Pharmacist => false,
        };
    }

    public function canVoidSale(): bool
    {
        return match ($this) {
            self::Owner, self::Manager => true,
            self::Cashier, self::Pharmacist => false,
        };
    }

    public function canRecordCreditPayment(): bool
    {
        return true;
    }

    public function canRecordExpense(): bool
    {
        return match ($this) {
            self::Owner, self::Manager, self::Pharmacist => true,
            self::Cashier => false,
        };
    }

    public function canViewReports(): bool
    {
        return match ($this) {
            self::Owner, self::Manager => true,
            self::Cashier, self::Pharmacist => false,
        };
    }

    public function canDispenseRestricted(): bool
    {
        return match ($this) {
            self::Owner, self::Pharmacist => true,
            self::Manager, self::Cashier => false,
        };
    }
}
