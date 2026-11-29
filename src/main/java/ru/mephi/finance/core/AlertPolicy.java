package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class AlertPolicy {
    private AlertPolicy() {
    }

    public static void update(Wallet before, Account after) {
        Wallet wallet = after.getWallet();
        Map<UUID, Category> previous = new HashMap<>();
        before.getCategories().forEach(category -> previous.put(category.getId(), category));
        for (Category category : wallet.getCategories()) {
            if (category.getBudget() == null) {
                continue;
            }
            BigDecimal spent = Statistics.spent(wallet, category.getId());
            BigDecimal oldSpent = Statistics.spent(before, category.getId());
            Category old = previous.get(category.getId());
            int stage = stage(category, spent);
            int oldStage = stage(old, oldSpent);
            boolean changedOverrun = stage == 3 && (spent.compareTo(oldSpent) != 0 || old == null
                    || old.getBudget() == null || category.getBudget().compareTo(old.getBudget()) != 0);
            if (stage > 0 && (stage != oldStage || changedOverrun)) {
                String prefix = "Категория «" + category.getName() + "»: ";
                BigDecimal remaining = category.getBudget().subtract(spent);
                if (stage == 3) {
                    notify(after, prefix + "бюджет превышен на " + remaining.abs().toPlainString() + ".");
                } else if (stage == 2) {
                    notify(after, prefix + "бюджет исчерпан, остаток 0.00.");
                } else {
                    notify(after, prefix + "использовано не менее 80% бюджета, остаток " + remaining.toPlainString() + ".");
                }
            }
        }
        BigDecimal balance = Statistics.balance(wallet);
        BigDecimal previousBalance = Statistics.balance(before);
        if (balance.signum() < 0 && (previousBalance.signum() >= 0 || balance.compareTo(previousBalance) < 0)) {
            notify(after, "Расходы превысили доходы. Баланс кошелька: " + balance.toPlainString() + ".");
        } else if (balance.signum() == 0 && previousBalance.signum() != 0) {
            notify(after, "Баланс кошелька достиг нуля: 0.00.");
        }
    }

    public static void notify(Account account, String message) {
        account.getNotifications().add(message);
        while (account.getNotifications().size() > 1000) {
            account.getNotifications().remove(0);
        }
    }

    private static int stage(Category category, BigDecimal spent) {
        if (category == null || category.getBudget() == null) {
            return 0;
        }
        int comparison = spent.compareTo(category.getBudget());
        if (comparison > 0) {
            return 3;
        }
        if (comparison == 0) {
            return 2;
        }
        return spent.multiply(new BigDecimal("100")).compareTo(
                category.getBudget().multiply(new BigDecimal("80"))) >= 0 ? 1 : 0;
    }
}
