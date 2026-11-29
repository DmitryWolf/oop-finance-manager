package ru.mephi.finance.core;

import java.util.LinkedHashMap;
import java.util.Map;

public final class FinanceState {
    private final Map<String, Account> accounts;

    public FinanceState() {
        this(new LinkedHashMap<>());
    }

    public FinanceState(Map<String, Account> accounts) {
        this.accounts = new LinkedHashMap<>(accounts);
    }

    public Map<String, Account> getAccounts() {
        return accounts;
    }

    public FinanceState copy() {
        Map<String, Account> copied = new LinkedHashMap<>();
        accounts.forEach((login, account) -> copied.put(login, account.copy()));
        return new FinanceState(copied);
    }
}
