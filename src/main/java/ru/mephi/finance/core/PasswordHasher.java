package ru.mephi.finance.core;

public interface PasswordHasher {
    String hash(char[] password);

    boolean verify(char[] password, String encoded);
}
