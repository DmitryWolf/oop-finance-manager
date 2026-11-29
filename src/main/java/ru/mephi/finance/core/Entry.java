package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

public final class Entry {
    private final UUID id;
    private final OperationType type;
    private final BigDecimal amount;
    private final UUID categoryId;
    private final LocalDate date;
    private final String description;
    private final UUID transferId;
    private final String counterparty;

    public Entry(UUID id, OperationType type, BigDecimal amount, UUID categoryId,
            LocalDate date, String description, UUID transferId, String counterparty) {
        this.id = id;
        this.type = type;
        this.amount = amount;
        this.categoryId = categoryId;
        this.date = date;
        this.description = description;
        this.transferId = transferId;
        this.counterparty = counterparty;
    }

    public UUID getId() {
        return id;
    }

    public OperationType getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public LocalDate getDate() {
        return date;
    }

    public String getDescription() {
        return description;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public Entry copy() {
        return new Entry(id, type, amount, categoryId, date, description, transferId, counterparty);
    }

    public boolean sameContent(Entry other) {
        return other != null && Objects.equals(id, other.id) && type == other.type
                && amount.compareTo(other.amount) == 0 && Objects.equals(categoryId, other.categoryId)
                && Objects.equals(date, other.date) && Objects.equals(description, other.description)
                && Objects.equals(transferId, other.transferId) && Objects.equals(counterparty, other.counterparty);
    }
}
