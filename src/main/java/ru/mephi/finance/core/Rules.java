package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

public final class Rules {
    public static final String INCOMING_TRANSFERS = "Переводы входящие";
    public static final String OUTGOING_TRANSFERS = "Переводы исходящие";
    public static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000.00");

    private Rules() {
    }

    public static String login(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_-]{2,31}")) {
            throw new FinanceException("Логин: 3–32 латинские буквы, цифры, _ или -; первый символ — буква или цифра.");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public static String categoryName(String value) {
        if (value == null || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new FinanceException("Название категории не должно содержать управляющие символы.");
        }
        String name = value.strip().replaceAll("\\s+", " ");
        if (name.isEmpty() || name.length() > 60) {
            throw new FinanceException("Название категории должно содержать от 1 до 60 символов.");
        }
        return name;
    }

    public static String categoryKey(String value) {
        return categoryName(value).toLowerCase(Locale.ROOT);
    }

    public static BigDecimal amount(String value) {
        return requireAmount(parseMoney(value));
    }

    public static BigDecimal budget(String value) {
        return requireBudget(parseMoney(value));
    }

    private static BigDecimal parseMoney(String value) {
        if (value == null || !value.matches("[0-9]{1,13}([.,][0-9]{1,2})?")) {
            throw new FinanceException("Введите сумму числом с максимум двумя знаками после точки или запятой.");
        }
        return new BigDecimal(value.replace(',', '.'));
    }

    public static BigDecimal requireAmount(BigDecimal value) {
        BigDecimal normalized = requireBudget(value);
        if (normalized.signum() == 0) {
            throw new FinanceException("Сумма операции должна быть больше нуля.");
        }
        return normalized;
    }

    public static BigDecimal requireBudget(BigDecimal value) {
        if (value == null || value.scale() > 2 || value.signum() < 0 || value.compareTo(MAX_AMOUNT) > 0) {
            throw new FinanceException("Сумма должна быть от 0 до 1000000000000, с точностью до копеек.");
        }
        return value.setScale(2);
    }

    public static void requirePassword(char[] value) {
        if (value == null || value.length < 8 || value.length > 128) {
            throw new FinanceException("Пароль должен содержать от 8 до 128 символов.");
        }
        boolean visible = false;
        for (char character : value) {
            if (Character.isISOControl(character)) {
                throw new FinanceException("Пароль не должен содержать управляющие символы.");
            }
            visible |= !Character.isWhitespace(character);
        }
        if (!visible) {
            throw new FinanceException("Пароль не должен состоять только из пробелов.");
        }
    }

    public static String description(String value) {
        String result = value == null ? "" : value;
        if (result.length() > 500 || result.codePoints().anyMatch(Character::isISOControl)) {
            throw new FinanceException("Описание: максимум 500 символов без управляющих символов.");
        }
        return result;
    }

    public static void requireDate(LocalDate date) {
        if (date == null || date.getYear() < 1900 || date.getYear() > 9999) {
            throw new FinanceException("Дата должна быть в диапазоне 1900-01-01 — 9999-12-31.");
        }
    }

    public static boolean reservedCategory(String name) {
        String key = categoryKey(name);
        return key.equals(categoryKey(INCOMING_TRANSFERS)) || key.equals(categoryKey(OUTGOING_TRANSFERS));
    }
}
