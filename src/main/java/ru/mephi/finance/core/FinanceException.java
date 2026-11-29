package ru.mephi.finance.core;

public final class FinanceException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public FinanceException(String message) {
        super(message);
    }

    public FinanceException(String message, Throwable cause) {
        super(message, cause);
    }
}
