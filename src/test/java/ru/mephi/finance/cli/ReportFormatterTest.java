package ru.mephi.finance.cli;

import org.junit.jupiter.api.Test;
import ru.mephi.finance.core.Category;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Report;
import ru.mephi.finance.core.Wallet;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportFormatterTest {
    @Test
    void separatesSelectedTotalsFromTheCompleteBalanceAndBudgets() {
        Report report = new Report(new BigDecimal("100"), new BigDecimal("25"), new BigDecimal("54700"),
                List.of(new Report.CategoryTotal("Зарплата", OperationType.INCOME, new BigDecimal("100"))),
                List.of(new Report.BudgetStatus("Продукты", new BigDecimal("4000"), new BigDecimal("800"))), 2);

        String text = ReportFormatter.report(report);

        assertTrue(text.contains("Доходы: 100.00"));
        assertTrue(text.contains("Расходы: 25.00"));
        assertTrue(text.contains("Разница выбранных доходов и расходов: 75.00"));
        assertTrue(text.contains("Общий баланс кошелька за всю историю: 54700.00"));
        assertTrue(text.contains("независимо от фильтра"));
        assertTrue(text.contains("3200.00"));
    }

    @Test
    void explainsAnEmptySelectionWithoutHidingTheWalletBalance() {
        Report report = new Report(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"),
                List.of(), List.of(), 0);

        String text = ReportFormatter.report(report);

        assertTrue(text.contains("В выбранных условиях операций нет."));
        assertTrue(text.contains("Общий баланс кошелька за всю историю: 100.00"));
        assertTrue(text.contains("Бюджеты не заданы."));
    }

    @Test
    void showsNegativeBudgetRemainders() {
        Report report = new Report(BigDecimal.ZERO, new BigDecimal("120"), new BigDecimal("-120"),
                List.of(), List.of(new Report.BudgetStatus("Еда", new BigDecimal("100"), new BigDecimal("120"))), 1);

        assertTrue(ReportFormatter.report(report).contains("-20.00"));
    }

    @Test
    void escapesCsvSeparatorsQuotesAndNewlines() {
        UUID categoryId = UUID.randomUUID();
        Category category = new Category(categoryId, "Еда; дом", OperationType.EXPENSE, null, false);
        Entry entry = new Entry(UUID.randomUUID(), OperationType.EXPENSE, new BigDecimal("12.50"), categoryId,
                LocalDate.of(2026, 11, 28), "Покупка \"хлеба\"\nна завтра", null, null);
        Wallet wallet = new Wallet(List.of(category), List.of(entry));

        String csv = ReportFormatter.csv(wallet, List.of(entry));

        assertTrue(csv.startsWith("id;date;type;category;amount;description;transfer_id;counterparty\r\n"));
        assertTrue(csv.contains(";\"Еда; дом\";12.50;\"Покупка \"\"хлеба\"\"\nна завтра\";;\r\n"));
    }

    @Test
    void prefixesFormulaLikeTextWithoutChangingNumericAmounts() {
        UUID categoryId = UUID.randomUUID();
        Category category = new Category(categoryId, "=SUM(A1:A2)", OperationType.EXPENSE, null, false);
        Entry entry = new Entry(UUID.randomUUID(), OperationType.EXPENSE, new BigDecimal("12"), categoryId,
                LocalDate.of(2026, 11, 28), "  +1+1", UUID.randomUUID(), "@sender");
        Wallet wallet = new Wallet(List.of(category), List.of(entry));

        String csv = ReportFormatter.csv(wallet, List.of(entry));

        assertTrue(csv.contains(";'=SUM(A1:A2);12.00;'  +1+1;"));
        assertTrue(csv.contains(";'@sender\r\n"));
        assertFalse(csv.contains(";'12.00;"));
    }

    @Test
    void historyUsesCategoryNamesAndCounterparties() {
        UUID categoryId = UUID.randomUUID();
        Category category = new Category(categoryId, "Переводы", OperationType.INCOME, null, true);
        Entry entry = new Entry(UUID.randomUUID(), OperationType.INCOME, new BigDecimal("25"), categoryId,
                LocalDate.of(2026, 11, 28), "Обед", UUID.randomUUID(), "alice");

        String history = ReportFormatter.history(new Wallet(List.of(category), List.of(entry)), List.of(entry));

        assertTrue(history.contains("Переводы"));
        assertTrue(history.contains("25.00"));
        assertTrue(history.contains("alice"));
        assertTrue(history.contains("Обед"));
    }
}
