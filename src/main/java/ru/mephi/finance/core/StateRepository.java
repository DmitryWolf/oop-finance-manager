package ru.mephi.finance.core;

public interface StateRepository extends AutoCloseable {
    FinanceState load();

    void save(FinanceState state);

    @Override
    void close();
}
