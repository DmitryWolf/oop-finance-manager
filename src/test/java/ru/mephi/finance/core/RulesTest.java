package ru.mephi.finance.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class RulesTest {
    @ParameterizedTest
    @ValueSource(strings = {"12.30", "12,30", "12.3", "12,3"})
    void acceptsDotOrCommaWithoutLosingKopecks(String value) {
        assertEquals(new BigDecimal("12.30"), Rules.amount(value));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "1.001", "NaN", "Infinity", "1e3", "+1", " 1", "1 ", "1,2.3", "1000000000001"})
    void rejectsInvalidTransactionAmounts(String value) {
        assertThrows(FinanceException.class, () -> Rules.amount(value));
    }

    @Test
    void allowsZeroBudgetAndExactMaximumAmount() {
        assertEquals(new BigDecimal("0.00"), Rules.budget("0"));
        assertEquals(new BigDecimal("1000000000000.00"), Rules.amount("1000000000000"));
    }

    @Test
    void rejectsExtraDecimalPlacesFromProgrammaticCallers() {
        assertThrows(FinanceException.class, () -> Rules.requireAmount(new BigDecimal("1.001")));
        assertThrows(FinanceException.class, () -> Rules.requireBudget(new BigDecimal("-0.01")));
    }

    @Test
    void normalizesLoginAndCategoryNames() {
        assertEquals("alice_01", Rules.login("Alice_01"));
        assertEquals("Еда дома", Rules.categoryName("  Еда   дома  "));
        assertEquals("еда дома", Rules.categoryKey("  ЕДА   ДОМА  "));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ab", "-alice", " alice", "alice ", "Иван", "alice@example.com"})
    void rejectsInvalidLogins(String value) {
        assertThrows(FinanceException.class, () -> Rules.login(value));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "Еда\nдома", "Еда\tдома"})
    void rejectsBlankOrControlCharacterCategoryNames(String value) {
        assertThrows(FinanceException.class, () -> Rules.categoryName(value));
    }

    @Test
    void checksPasswordLengthAndControlCharacters() {
        assertThrows(FinanceException.class, () -> Rules.requirePassword("short".toCharArray()));
        assertThrows(FinanceException.class, () -> Rules.requirePassword("        ".toCharArray()));
        assertThrows(FinanceException.class, () -> Rules.requirePassword("password\n".toCharArray()));
        assertThrows(FinanceException.class, () -> Rules.requirePassword("x".repeat(129).toCharArray()));
    }

    @Test
    void validatesDateBoundariesAndDescriptions() {
        Rules.requireDate(LocalDate.of(1900, 1, 1));
        Rules.requireDate(LocalDate.of(9999, 12, 31));
        assertThrows(FinanceException.class, () -> Rules.requireDate(LocalDate.of(1899, 12, 31)));
        assertThrows(FinanceException.class, () -> Rules.requireDate(LocalDate.of(10000, 1, 1)));
        assertEquals("", Rules.description(null));
        assertThrows(FinanceException.class, () -> Rules.description("x".repeat(501)));
        assertThrows(FinanceException.class, () -> Rules.description("text\nnext"));
    }
}
