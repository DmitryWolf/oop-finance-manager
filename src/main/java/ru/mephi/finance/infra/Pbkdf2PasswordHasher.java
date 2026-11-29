package ru.mephi.finance.infra;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.PasswordHasher;
import ru.mephi.finance.core.Rules;

public final class Pbkdf2PasswordHasher implements PasswordHasher {
    private static final String PREFIX = "pbkdf2-sha256";
    private static final int ITERATIONS = 600000;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private final SecureRandom random = new SecureRandom();

    @Override
    public String hash(char[] password) {
        Rules.requirePassword(password);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        byte[] derived = derive(password, salt, ITERATIONS);
        try {
            return PREFIX + "$" + ITERATIONS + "$" + Base64.getEncoder().encodeToString(salt)
                    + "$" + Base64.getEncoder().encodeToString(derived);
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    @Override
    public boolean verify(char[] password, String encoded) {
        if (password == null || password.length < 8 || password.length > 128
                || encoded == null || encoded.length() > 512) {
            return false;
        }
        try {
            Rules.requirePassword(password);
        } catch (FinanceException exception) {
            return false;
        }
        int iterations;
        byte[] salt;
        byte[] expected;
        try {
            String[] fields = encoded.split("\\$", -1);
            if (fields.length != 4 || !PREFIX.equals(fields[0]) || !fields[1].matches("[1-9][0-9]{5,6}")) {
                return false;
            }
            iterations = Integer.parseInt(fields[1]);
            if (iterations < 100000 || iterations > 1000000) {
                return false;
            }
            salt = Base64.getDecoder().decode(fields[2]);
            expected = Base64.getDecoder().decode(fields[3]);
            if (salt.length < SALT_BYTES || salt.length > 64 || expected.length != HASH_BYTES
                    || !Base64.getEncoder().encodeToString(salt).equals(fields[2])
                    || !Base64.getEncoder().encodeToString(expected).equals(fields[3])) {
                return false;
            }
        } catch (IllegalArgumentException exception) {
            return false;
        }
        byte[] actual = derive(password, salt, iterations);
        try {
            return MessageDigest.isEqual(expected, actual);
        } finally {
            Arrays.fill(expected, (byte) 0);
            Arrays.fill(actual, (byte) 0);
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations) {
        PBEKeySpec specification = new PBEKeySpec(password, salt, iterations, HASH_BYTES * 8);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded();
        } catch (GeneralSecurityException exception) {
            throw new FinanceException("Не удалось выполнить защищённое хеширование пароля.");
        } finally {
            specification.clearPassword();
        }
    }
}
