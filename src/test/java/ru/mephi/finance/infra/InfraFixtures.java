package ru.mephi.finance.infra;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import ru.mephi.finance.core.Account;
import ru.mephi.finance.core.Category;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.FinanceState;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Wallet;

final class InfraFixtures {
    static final UUID INCOME_CATEGORY = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    static final UUID EXPENSE_CATEGORY = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    static final LocalDate DATE = LocalDate.of(2026, 11, 28);

    private InfraFixtures() {
    }

    static Wallet wallet() {
        Category income = new Category(INCOME_CATEGORY, "Зарплата", OperationType.INCOME, null, false);
        Category expense = new Category(EXPENSE_CATEGORY, "Продукты", OperationType.EXPENSE,
                new BigDecimal("4000.00"), false);
        Entry salary = new Entry(UUID.fromString("11111111-1111-4111-8111-111111111111"), OperationType.INCOME,
                new BigDecimal("63000.00"), INCOME_CATEGORY, DATE, "Зарплата за ноябрь", null, null);
        Entry food = new Entry(UUID.fromString("22222222-2222-4222-8222-222222222222"), OperationType.EXPENSE,
                new BigDecimal("800.25"), EXPENSE_CATEGORY, DATE, "Покупки", null, null);
        return new Wallet(List.of(income, expense), List.of(salary, food));
    }

    static FinanceState state() {
        FinanceState state = new FinanceState();
        state.getAccounts().put("alice", new Account("alice", "fake-hash-alice", wallet(), List.of("Уведомление")));
        state.getAccounts().put("bob", new Account("bob", "fake-hash-bob", new Wallet(), List.of()));
        return state;
    }
}
