package ru.mephi.finance.cli;

import ru.mephi.finance.core.Category;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Report;
import ru.mephi.finance.core.Wallet;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReportFormatter {
    private ReportFormatter() {
    }

    public static String report(Report report) {
        StringBuilder result = new StringBuilder("Отчёт по выбранным операциям\n");
        result.append("Операций: ").append(report.getOperationCount()).append('\n');
        if (report.getOperationCount() == 0) {
            result.append("В выбранных условиях операций нет.\n");
        }
        result.append("Доходы: ").append(money(report.getIncome())).append('\n');
        result.append("Расходы: ").append(money(report.getExpense())).append('\n');
        result.append("Разница выбранных доходов и расходов: ")
                .append(money(report.getIncome().subtract(report.getExpense()))).append('\n');

        List<List<String>> categories = new ArrayList<>();
        for (Report.CategoryTotal total : report.getCategoryTotals()) {
            categories.add(List.of(type(total.getType()), total.getName(), money(total.getAmount())));
        }
        if (!categories.isEmpty()) {
            result.append('\n').append(table(List.of("Тип", "Категория", "Сумма"), categories));
        }

        result.append("\nОбщий баланс кошелька за всю историю: ")
                .append(money(report.getBalance())).append('\n');
        result.append("Бюджеты категорий за всю историю, независимо от фильтра:\n");
        List<List<String>> budgets = new ArrayList<>();
        for (Report.BudgetStatus budget : report.getBudgets()) {
            budgets.add(List.of(budget.getName(), money(budget.getLimit()),
                    money(budget.getSpent()), money(budget.getRemaining())));
        }
        if (budgets.isEmpty()) {
            result.append("Бюджеты не заданы.\n");
        } else {
            result.append(table(List.of("Категория", "Бюджет", "Потрачено", "Остаток"), budgets));
        }
        return result.toString();
    }

    public static String categories(Wallet wallet) {
        if (wallet.getCategories().isEmpty()) {
            return "Категорий пока нет. Добавьте их командой category add.\n";
        }
        List<List<String>> rows = new ArrayList<>();
        for (Category category : wallet.getCategories()) {
            rows.add(List.of(type(category.getType()), category.getName(),
                    category.getBudget() == null ? "не задан" : money(category.getBudget()),
                    category.isSystem() ? "да" : "нет"));
        }
        return table(List.of("Тип", "Категория", "Бюджет", "Системная"), rows);
    }

    public static String history(Wallet wallet, List<Entry> entries) {
        if (entries.isEmpty()) {
            return "В выбранных условиях операций нет.\n";
        }
        Map<UUID, String> names = categoryNames(wallet);
        List<List<String>> rows = new ArrayList<>();
        for (Entry entry : entries) {
            rows.add(List.of(entry.getDate().toString(), type(entry.getType()), money(entry.getAmount()),
                    names.getOrDefault(entry.getCategoryId(), "Неизвестная категория"),
                    text(entry.getDescription()), text(entry.getCounterparty())));
        }
        return table(List.of("Дата", "Тип", "Сумма", "Категория", "Описание", "Контрагент"), rows);
    }

    public static String csv(Wallet wallet, List<Entry> entries) {
        StringBuilder result = new StringBuilder("id;date;type;category;amount;description;transfer_id;counterparty\r\n");
        Map<UUID, String> names = categoryNames(wallet);
        for (Entry entry : entries) {
            result.append(entry.getId()).append(';').append(entry.getDate()).append(';')
                    .append(entry.getType()).append(';')
                    .append(csvText(names.getOrDefault(entry.getCategoryId(), "Неизвестная категория")))
                    .append(';').append(money(entry.getAmount())).append(';')
                    .append(csvText(entry.getDescription())).append(';')
                    .append(entry.getTransferId() == null ? "" : entry.getTransferId()).append(';')
                    .append(csvText(entry.getCounterparty())).append("\r\n");
        }
        return result.toString();
    }

    public static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static Map<UUID, String> categoryNames(Wallet wallet) {
        Map<UUID, String> names = new HashMap<>();
        for (Category category : wallet.getCategories()) {
            names.put(category.getId(), category.getName());
        }
        return names;
    }

    private static String type(OperationType type) {
        return type == OperationType.INCOME ? "Доход" : "Расход";
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static String csvText(String value) {
        String safe = text(value);
        String stripped = safe.stripLeading();
        if (!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0) {
            safe = "'" + safe;
        }
        if (safe.indexOf(';') >= 0 || safe.indexOf('"') >= 0
                || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }

    private static String table(List<String> headers, List<List<String>> rows) {
        int[] widths = new int[headers.size()];
        for (int index = 0; index < headers.size(); index++) {
            widths[index] = headers.get(index).length();
        }
        for (List<String> row : rows) {
            for (int index = 0; index < row.size(); index++) {
                widths[index] = Math.max(widths[index], row.get(index).length());
            }
        }
        StringBuilder result = new StringBuilder();
        appendRow(result, headers, widths);
        List<String> separator = new ArrayList<>();
        for (int width : widths) {
            separator.add("-".repeat(width));
        }
        appendRow(result, separator, widths);
        for (List<String> row : rows) {
            appendRow(result, row, widths);
        }
        return result.toString();
    }

    private static void appendRow(StringBuilder result, List<String> row, int[] widths) {
        for (int index = 0; index < row.size(); index++) {
            if (index > 0) {
                result.append(" | ");
            }
            String value = row.get(index);
            result.append(value).append(" ".repeat(widths[index] - value.length()));
        }
        result.append('\n');
    }
}
