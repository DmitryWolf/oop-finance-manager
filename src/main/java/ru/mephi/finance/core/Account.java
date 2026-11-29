package ru.mephi.finance.core;

import java.util.ArrayList;
import java.util.List;

public final class Account {
    private final String login;
    private final String passwordHash;
    private final Wallet wallet;
    private final List<String> notifications;

    public Account(String login, String passwordHash, Wallet wallet, List<String> notifications) {
        this.login = login;
        this.passwordHash = passwordHash;
        this.wallet = wallet;
        this.notifications = new ArrayList<>(notifications);
    }

    public String getLogin() {
        return login;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Wallet getWallet() {
        return wallet;
    }

    public List<String> getNotifications() {
        return notifications;
    }

    public Account copy() {
        return new Account(login, passwordHash, wallet.copy(), notifications);
    }
}
