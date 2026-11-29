package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Report {
    private final BigDecimal income;
    private final BigDecimal expense;
    private final BigDecimal balance;
    private final List<CategoryTotal> categoryTotals;
    private final List<BudgetStatus> budgets;
    private final int operationCount;

    public Report(BigDecimal income, BigDecimal expense, BigDecimal balance,
            List<CategoryTotal> categoryTotals, List<BudgetStatus> budgets, int operationCount) {
        this.income = income;
        this.expense = expense;
        this.balance = balance;
        this.categoryTotals = Collections.unmodifiableList(new ArrayList<>(categoryTotals));
        this.budgets = Collections.unmodifiableList(new ArrayList<>(budgets));
        this.operationCount = operationCount;
    }

    public BigDecimal getIncome() {
        return income;
    }

    public BigDecimal getExpense() {
        return expense;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public List<CategoryTotal> getCategoryTotals() {
        return categoryTotals;
    }

    public List<BudgetStatus> getBudgets() {
        return budgets;
    }

    public int getOperationCount() {
        return operationCount;
    }

    public static final class CategoryTotal {
        private final String name;
        private final OperationType type;
        private final BigDecimal amount;

        public CategoryTotal(String name, OperationType type, BigDecimal amount) {
            this.name = name;
            this.type = type;
            this.amount = amount;
        }

        public String getName() {
            return name;
        }

        public OperationType getType() {
            return type;
        }

        public BigDecimal getAmount() {
            return amount;
        }
    }

    public static final class BudgetStatus {
        private final String name;
        private final BigDecimal limit;
        private final BigDecimal spent;

        public BudgetStatus(String name, BigDecimal limit, BigDecimal spent) {
            this.name = name;
            this.limit = limit;
            this.spent = spent;
        }

        public String getName() {
            return name;
        }

        public BigDecimal getLimit() {
            return limit;
        }

        public BigDecimal getSpent() {
            return spent;
        }

        public BigDecimal getRemaining() {
            return limit.subtract(spent);
        }
    }
}
