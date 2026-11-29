package ru.mephi.finance.infra;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mephi.finance.core.FinanceException;

class Pbkdf2PasswordHasherTest {
    private static final String PASSWORD = "Тестовый пароль 42";
    private static String encoded;
    private final Pbkdf2PasswordHasher hasher = new Pbkdf2PasswordHasher();

    @BeforeAll
    static void createHash() {
        encoded = new Pbkdf2PasswordHasher().hash(PASSWORD.toCharArray());
    }

    @Test
    void verifiesTheCorrectPasswordWithoutModifyingTheCallersArray() {
        char[] input = PASSWORD.toCharArray();

        assertTrue(hasher.verify(input, encoded));
        assertArrayEquals(PASSWORD.toCharArray(), input);
    }

    @Test
    void rejectsTheWrongPassword() {
        assertFalse(hasher.verify("Другой пароль 42".toCharArray(), encoded));
    }

    @Test
    void usesIndependentRandomSaltsAndTheSpecifiedWorkFactor() {
        char[] password = PASSWORD.toCharArray();
        String second = hasher.hash(password);
        String[] fields = encoded.split("\\$");

        assertNotEquals(encoded, second);
        assertEquals("pbkdf2-sha256", fields[0]);
        assertEquals("600000", fields[1]);
        assertEquals(16, Base64.getDecoder().decode(fields[2]).length);
        assertEquals(32, Base64.getDecoder().decode(fields[3]).length);
        assertNotEquals(fields[2], second.split("\\$")[2]);
        assertFalse(encoded.contains(PASSWORD));
        assertArrayEquals(PASSWORD.toCharArray(), password);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"plain-password", "wrong$600000$salt$hash", "pbkdf2-sha256$1$AA==$AA==",
            "pbkdf2-sha256$999999999$AA==$AA==", "pbkdf2-sha256$600000$!$!",
            "pbkdf2-sha256$600000$AA==$AA==", "pbkdf2-sha256$0600000$AA==$AA=="})
    void malformedStoredHashesAreRejectedWithoutExpensiveDerivation(String hash) {
        assertFalse(hasher.verify(PASSWORD.toCharArray(), hash));
    }

    @Test
    void rejectsOversizedHashEncoding() {
        assertFalse(hasher.verify(PASSWORD.toCharArray(), "a".repeat(513)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"short", "        ", "password\nline"})
    void validatesPasswordsBeforeHashing(String value) {
        char[] input = value == null ? null : value.toCharArray();

        assertThrows(FinanceException.class, () -> hasher.hash(input));
        assertFalse(hasher.verify(input, encoded));
    }

    @Test
    void rejectsPasswordsLongerThanTheConfiguredBoundary() {
        char[] input = "a".repeat(129).toCharArray();

        assertThrows(FinanceException.class, () -> hasher.hash(input));
        assertFalse(hasher.verify(input, encoded));
    }
}
