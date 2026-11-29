package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.util.UUID;

public final class Category {
    private final UUID id;
    private final String name;
    private final OperationType type;
    private final BigDecimal budget;
    private final boolean system;

    public Category(UUID id, String name, OperationType type, BigDecimal budget, boolean system) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.budget = budget;
        this.system = system;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public OperationType getType() {
        return type;
    }

    public BigDecimal getBudget() {
        return budget;
    }

    public boolean isSystem() {
        return system;
    }

    public Category copy() {
        return new Category(id, name, type, budget, system);
    }

    public Category withName(String value) {
        return new Category(id, value, type, budget, system);
    }

    public Category withBudget(BigDecimal value) {
        return new Category(id, name, type, value, system);
    }
}
