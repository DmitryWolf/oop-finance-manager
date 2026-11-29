package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class Statistics {
    private Statistics() {
    }

    public static BigDecimal balance(Wallet wallet) {
        BigDecimal total = Rules.ZERO;
        for (Entry entry : wallet.getEntries()) {
            total = entry.getType() == OperationType.INCOME
                    ? total.add(entry.getAmount()) : total.subtract(entry.getAmount());
        }
        return total;
    }

    public static BigDecimal spent(Wallet wallet, UUID categoryId) {
        BigDecimal total = Rules.ZERO;
        for (Entry entry : wallet.getEntries()) {
            if (entry.getType() == OperationType.EXPENSE && entry.getCategoryId().equals(categoryId)) {
                total = total.add(entry.getAmount());
            }
        }
        return total;
    }

    public static List<Entry> select(Wallet wallet, Set<String> names, LocalDate from, LocalDate to) {
        Set<UUID> ids = categoryIds(wallet, names);
        if (from != null) {
            Rules.requireDate(from);
        }
        if (to != null) {
            Rules.requireDate(to);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new FinanceException("Начальная дата не должна быть позже конечной.");
        }
        List<Entry> selected = new ArrayList<>();
        for (Entry entry : wallet.getEntries()) {
            if (ids.contains(entry.getCategoryId()) && (from == null || !entry.getDate().isBefore(from))
                    && (to == null || !entry.getDate().isAfter(to))) {
                selected.add(entry);
            }
        }
        return Collections.unmodifiableList(selected);
    }

    public static Report report(Wallet wallet, Set<String> names, LocalDate from, LocalDate to) {
        List<Entry> entries = select(wallet, names, from, to);
        Set<UUID> ids = categoryIds(wallet, names);
        BigDecimal income = Rules.ZERO;
        BigDecimal expense = Rules.ZERO;
        Map<UUID, BigDecimal> totals = new HashMap<>();
        for (Entry entry : entries) {
            if (entry.getType() == OperationType.INCOME) {
                income = income.add(entry.getAmount());
            } else {
                expense = expense.add(entry.getAmount());
            }
            totals.merge(entry.getCategoryId(), entry.getAmount(), BigDecimal::add);
        }
        List<Report.CategoryTotal> categoryTotals = new ArrayList<>();
        List<Report.BudgetStatus> budgets = new ArrayList<>();
        for (Category category : wallet.getCategories()) {
            if (ids.contains(category.getId())) {
                categoryTotals.add(new Report.CategoryTotal(category.getName(), category.getType(),
                        totals.getOrDefault(category.getId(), Rules.ZERO)));
            }
            if (category.getBudget() != null) {
                budgets.add(new Report.BudgetStatus(category.getName(), category.getBudget(),
                        spent(wallet, category.getId())));
            }
        }
        return new Report(income, expense, balance(wallet), categoryTotals, budgets, entries.size());
    }

    private static Set<UUID> categoryIds(Wallet wallet, Set<String> names) {
        Set<UUID> result = new HashSet<>();
        if (names == null || names.isEmpty()) {
            wallet.getCategories().forEach(category -> result.add(category.getId()));
            return result;
        }
        Set<String> requested = new LinkedHashSet<>();
        names.forEach(name -> requested.add(Rules.categoryKey(name)));
        for (Category category : wallet.getCategories()) {
            if (requested.remove(Rules.categoryKey(category.getName()))) {
                result.add(category.getId());
            }
        }
        if (!requested.isEmpty()) {
            throw new FinanceException("Категории не найдены: " + String.join(", ", requested) + ".");
        }
        return result;
    }
}
