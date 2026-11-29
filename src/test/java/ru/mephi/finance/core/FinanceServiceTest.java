package ru.mephi.finance.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.mephi.finance.core.FinanceTestSupport.money;
import static ru.mephi.finance.core.FinanceTestSupport.password;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FinanceServiceTest {
    private FinanceTestSupport.MemoryRepository repository;
    private FinanceTestSupport.MemorySnapshots snapshots;
    private FinanceService service;

    @BeforeEach
    void setUp() {
        repository = new FinanceTestSupport.MemoryRepository();
        snapshots = new FinanceTestSupport.MemorySnapshots();
        service = new FinanceService(repository, new FinanceTestSupport.FakeHasher(), snapshots, FinanceTestSupport.CLOCK);
    }

    @Test
    void registrationPersistsCanonicalLoginWithoutStartingSession() {
        service.register("Alice", password());

        assertTrue(service.currentLogin().isEmpty());
        assertTrue(repository.stored().getAccounts().containsKey("alice"));
        assertNotEquals(new String(password()), repository.stored().getAccounts().get("alice").getPasswordHash());
    }

    @Test
    void rejectsDuplicateLoginIgnoringCase() {
        service.register("Alice", password());

        assertThrows(FinanceException.class, () -> service.register("ALICE", password()));
        assertEquals(1, repository.stored().getAccounts().size());
    }

    @Test
    void rejectsRegistrationInsideAnotherUsersSession() {
        startAlice();

        assertThrows(FinanceException.class, () -> service.register("bob", password()));
        assertEquals("alice", service.currentLogin().orElseThrow());
    }

    @Test
    void incorrectPasswordDoesNotStartSession() {
        service.register("alice", password());

        assertThrows(FinanceException.class, () -> service.login("alice", "wrong-password".toCharArray()));
        assertTrue(service.currentLogin().isEmpty());
    }

    @Test
    void successfulLoginReloadsStoredWallet() {
        service.register("alice", password());
        FinanceState external = repository.stored();
        external.getAccounts().get("alice").getWallet().getCategories().add(
                new Category(UUID.randomUUID(), "Внешняя", OperationType.EXPENSE, null, false));
        repository.save(external);

        service.login("ALICE", password());

        assertEquals("Внешняя", service.wallet().getCategories().get(0).getName());
    }

    @Test
    void failedReloadDoesNotStartSession() {
        service.register("alice", password());
        repository.failLoading(true);

        assertThrows(FinanceException.class, () -> service.login("alice", password()));
        assertTrue(service.currentLogin().isEmpty());
    }

    @Test
    void guestCannotReadOrModifyWallet() {
        assertThrows(FinanceException.class, service::wallet);
        assertThrows(FinanceException.class, () -> service.createCategory(OperationType.INCOME, "Зарплата"));
        assertThrows(FinanceException.class, () -> service.report(Set.of(), null, null));
        assertThrows(FinanceException.class, service::exportSnapshot);
        assertTrue(service.takeNotifications().isEmpty());
    }

    @Test
    void differentUsersHaveSeparateWallets() {
        startAlice();
        salary("100.00");
        service.logout();
        service.register("bob", password());
        service.login("bob", password());

        assertTrue(service.wallet().getCategories().isEmpty());
        assertEquals(money("0"), all().getBalance());
        service.logout();
        service.login("alice", password());
        assertEquals(money("100"), all().getBalance());
    }

    @Test
    void logoutSavesBeforeClearingSession() {
        startAlice();
        int savesBefore = repository.saves();

        service.logout();

        assertEquals(savesBefore + 1, repository.saves());
        assertTrue(service.currentLogin().isEmpty());
    }

    @Test
    void failedLogoutKeepsSessionAvailableForRetry() {
        startAlice();
        repository.failSaving(true);

        assertThrows(FinanceException.class, service::logout);
        assertEquals("alice", service.currentLogin().orElseThrow());
    }

    @Test
    void failedRegistrationDoesNotCreateAnAccount() {
        repository.failSaving(true);

        assertThrows(FinanceException.class, () -> service.register("alice", password()));
        assertTrue(repository.stored().getAccounts().isEmpty());
        assertTrue(service.currentLogin().isEmpty());
    }

    @Test
    void callersCannotModifyWalletThroughReturnedCopy() {
        startAlice();
        salary("100");
        Wallet copy = service.wallet();

        copy.getCategories().clear();
        copy.getEntries().clear();

        assertEquals(1, service.wallet().getCategories().size());
        assertEquals(1, service.wallet().getEntries().size());
        assertEquals(money("100"), all().getBalance());
    }

    @Test
    void categoryNamesAreUniqueAcrossTypesAfterNormalization() {
        startAlice();
        service.createCategory(OperationType.EXPENSE, "  Еда   дома  ");

        assertThrows(FinanceException.class, () -> service.createCategory(OperationType.INCOME, "ЕДА ДОМА"));
        assertEquals("Еда дома", service.wallet().getCategories().get(0).getName());
    }

    @Test
    void categoryRenamePreservesItsIdAndOperationHistory() {
        startAlice();
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.add(OperationType.EXPENSE, money("25"), "Еда", null, null);
        UUID categoryId = service.wallet().getCategories().get(0).getId();

        service.renameCategory("Еда", "Продукты");

        assertEquals(categoryId, service.wallet().getCategories().get(0).getId());
        assertEquals(categoryId, service.wallet().getEntries().get(0).getCategoryId());
        assertEquals(money("25"), service.report(Set.of("Продукты"), null, null).getExpense());
        assertThrows(FinanceException.class, () -> service.report(Set.of("Еда"), null, null));
    }

    @Test
    void cannotDeleteReferencedCategory() {
        startAlice();
        salary("100");

        assertThrows(FinanceException.class, () -> service.deleteCategory("Зарплата"));
        assertEquals(1, service.wallet().getEntries().size());
    }

    @Test
    void budgetMustBeRemovedBeforeDeletingUnusedCategory() {
        startAlice();
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.setBudget("Еда", money("0"));

        assertThrows(FinanceException.class, () -> service.deleteCategory("Еда"));
        service.removeBudget("Еда");
        service.deleteCategory("Еда");
        assertTrue(service.wallet().getCategories().isEmpty());
    }

    @Test
    void operationTypeMustMatchCategoryType() {
        startAlice();
        service.createCategory(OperationType.INCOME, "Зарплата");

        assertThrows(FinanceException.class,
                () -> service.add(OperationType.EXPENSE, money("10"), "Зарплата", null, null));
        assertThrows(FinanceException.class, () -> service.setBudget("Зарплата", money("10")));
        assertTrue(service.wallet().getEntries().isEmpty());
    }

    @Test
    void sampleReportMatchesIncomeExpenseBalanceAndBudgetRemainder() {
        startAlice();
        salary("60000");
        service.createCategory(OperationType.INCOME, "Премия");
        service.add(OperationType.INCOME, money("3000"), "Премия", null, "");
        expenseCategory("Еда", "4000");
        expenseCategory("Жильё", "3500");
        expenseCategory("Транспорт", "800");
        service.setBudget("Транспорт", money("4000"));

        Report report = all();

        assertEquals(money("63000"), report.getIncome());
        assertEquals(money("8300"), report.getExpense());
        assertEquals(money("54700"), report.getBalance());
        assertEquals(5, report.getOperationCount());
        assertEquals(money("800"), report.getBudgets().get(0).getSpent());
        assertEquals(money("3200"), report.getBudgets().get(0).getRemaining());
    }

    @Test
    void usesExactDecimalArithmeticAndDefaultsToClockDate() {
        startAlice();
        salary("0.10");
        service.add(OperationType.INCOME, money("0.20"), "Зарплата", null, null);
        expenseCategory("Еда", "0.05");

        assertEquals(money("0.25"), all().getBalance());
        assertEquals(FinanceTestSupport.TODAY, service.wallet().getEntries().get(0).getDate());
        assertEquals("", service.wallet().getEntries().get(0).getDescription());
    }

    @Test
    void filtersCombineCategoriesWithOrAndInclusiveDateBounds() {
        startAlice();
        salary("10000");
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.createCategory(OperationType.EXPENSE, "Транспорт");
        LocalDate from = FinanceTestSupport.TODAY.minusDays(2);
        service.add(OperationType.EXPENSE, money("100"), "Еда", from, "");
        service.add(OperationType.EXPENSE, money("200"), "Транспорт", FinanceTestSupport.TODAY, "");
        service.add(OperationType.EXPENSE, money("300"), "Еда", FinanceTestSupport.TODAY.plusDays(1), "");
        expenseCategory("Прочее", "50");
        service.setBudget("Еда", money("1000"));

        Report selected = service.report(Set.of("Еда", "Транспорт"), from, FinanceTestSupport.TODAY);

        assertEquals(2, selected.getOperationCount());
        assertEquals(money("300"), selected.getExpense());
        assertEquals(money("0"), selected.getIncome());
        assertEquals(money("9350"), selected.getBalance());
        assertEquals(money("400"), selected.getBudgets().get(0).getSpent());
        assertEquals(2, service.history(Set.of("Еда", "Транспорт"), from, FinanceTestSupport.TODAY).size());
    }

    @Test
    void rejectsUnknownCategoryAndReversedPeriod() {
        startAlice();

        FinanceException unknown = assertThrows(FinanceException.class,
                () -> service.report(Set.of("несуществующая"), null, null));
        assertTrue(unknown.getMessage().contains("несуществующая"));
        assertThrows(FinanceException.class,
                () -> service.history(Set.of(), FinanceTestSupport.TODAY, FinanceTestSupport.TODAY.minusDays(1)));
    }

    @Test
    void emptySelectionProducesZeroTotalsButKeepsWalletBalance() {
        startAlice();
        salary("100");

        Report result = service.report(Set.of(), FinanceTestSupport.TODAY.plusDays(1), null);

        assertEquals(0, result.getOperationCount());
        assertEquals(money("0"), result.getIncome());
        assertEquals(money("0"), result.getExpense());
        assertEquals(money("100"), result.getBalance());
    }

    @Test
    void budgetNotificationsOccurOnlyWhenCrossingEightyHundredAndOverBudget() {
        startAlice();
        salary("1000");
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.setBudget("Еда", money("100"));
        service.takeNotifications();

        service.add(OperationType.EXPENSE, money("79"), "Еда", null, "");
        assertTrue(service.takeNotifications().isEmpty());
        service.add(OperationType.EXPENSE, money("1"), "Еда", null, "");
        assertFalse(service.takeNotifications().isEmpty());
        service.add(OperationType.EXPENSE, money("1"), "Еда", null, "");
        assertTrue(service.takeNotifications().isEmpty());
        service.add(OperationType.EXPENSE, money("19"), "Еда", null, "");
        assertFalse(service.takeNotifications().isEmpty());
        service.add(OperationType.EXPENSE, money("0.01"), "Еда", null, "");
        assertFalse(service.takeNotifications().isEmpty());
        assertEquals(money("-0.01"), all().getBudgets().get(0).getRemaining());
    }

    @Test
    void zeroBudgetAllowsExpenseAndProducesOverspendingWarning() {
        startAlice();
        salary("10");
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.setBudget("Еда", money("0"));
        service.takeNotifications();

        service.add(OperationType.EXPENSE, money("0.01"), "Еда", null, "");

        assertEquals(money("-0.01"), all().getBudgets().get(0).getRemaining());
        assertFalse(service.takeNotifications().isEmpty());
    }

    @Test
    void budgetEditRecalculatesThresholdAgainstExistingExpenses() {
        startAlice();
        salary("1000");
        expenseCategory("Еда", "80");
        service.setBudget("Еда", money("1000"));
        service.takeNotifications();

        service.setBudget("Еда", money("100"));

        assertFalse(service.takeNotifications().isEmpty());
        assertEquals(money("20"), all().getBudgets().get(0).getRemaining());
    }

    @Test
    void warnsAtZeroBalanceAndAllowsNegativeBalanceWithWarning() {
        startAlice();
        salary("10");
        service.createCategory(OperationType.EXPENSE, "Еда");
        service.takeNotifications();

        service.add(OperationType.EXPENSE, money("10"), "Еда", null, "");
        assertEquals(money("0"), all().getBalance());
        assertFalse(service.takeNotifications().isEmpty());
        service.add(OperationType.EXPENSE, money("1"), "Еда", null, "");
        assertEquals(money("-1"), all().getBalance());
        assertFalse(service.takeNotifications().isEmpty());
    }

    @Test
    void notificationsBelongToTheirOwnerAndAreDrainedPersistently() {
        prepareAliceAndBob();
        expenseCategory("Еда", "1");
        service.logout();
        service.login("bob", password());
        assertTrue(service.takeNotifications().isEmpty());
        service.logout();
        service.login("alice", password());

        assertFalse(service.takeNotifications().isEmpty());
        assertTrue(service.takeNotifications().isEmpty());
        assertTrue(repository.stored().getAccounts().get("alice").getNotifications().isEmpty());
    }

    @Test
    void failedExpenseSaveLeavesMemoryAndStoredBalanceUnchanged() {
        startAlice();
        salary("100");
        service.createCategory(OperationType.EXPENSE, "Еда");
        int saved = repository.saves();
        repository.failSaving(true);

        assertThrows(FinanceException.class,
                () -> service.add(OperationType.EXPENSE, money("20"), "Еда", null, ""));
        assertEquals(money("100"), all().getBalance());
        assertEquals(1, repository.stored().getAccounts().get("alice").getWallet().getEntries().size());
        assertEquals(saved, repository.saves());
    }

    @Test
    void transferCreatesPairedEntriesInOneSaveAndNotifiesBothOwners() {
        prepareAliceAndBob();
        salary("100");
        service.takeNotifications();
        int savesBefore = repository.saves();

        service.transfer("BOB", money("25"), "Возврат долга");

        assertEquals(savesBefore + 1, repository.saves());
        assertEquals(money("75"), all().getBalance());
        Entry outgoing = transferEntry(service.wallet());
        assertEquals(OperationType.EXPENSE, outgoing.getType());
        assertEquals("bob", outgoing.getCounterparty());
        assertFalse(service.takeNotifications().isEmpty());
        service.logout();
        service.login("bob", password());
        Entry incoming = transferEntry(service.wallet());
        assertEquals(OperationType.INCOME, incoming.getType());
        assertEquals("alice", incoming.getCounterparty());
        assertEquals(outgoing.getTransferId(), incoming.getTransferId());
        assertEquals(outgoing.getAmount(), incoming.getAmount());
        assertNotEquals(outgoing.getId(), incoming.getId());
        assertEquals(money("25"), all().getBalance());
        assertFalse(service.takeNotifications().isEmpty());
        StateValidator.validate(repository.stored());
    }

    @Test
    void rejectsSelfUnknownAndUnaffordableTransfersWithoutChangingBalance() {
        prepareAliceAndBob();
        salary("100");

        assertThrows(FinanceException.class, () -> service.transfer("alice", money("1"), ""));
        assertThrows(FinanceException.class, () -> service.transfer("nobody", money("1"), ""));
        assertThrows(FinanceException.class, () -> service.transfer("bob", money("100.01"), ""));
        assertEquals(money("100"), all().getBalance());
        assertTrue(repository.stored().getAccounts().get("bob").getWallet().getEntries().isEmpty());
    }

    @Test
    void failedTransferSaveDoesNotChangeEitherWallet() {
        prepareAliceAndBob();
        salary("100");
        repository.failSaving(true);

        assertThrows(FinanceException.class, () -> service.transfer("bob", money("25"), ""));

        assertEquals(money("100"), all().getBalance());
        assertTrue(repository.stored().getAccounts().get("bob").getWallet().getEntries().isEmpty());
        assertEquals(1, repository.stored().getAccounts().get("alice").getWallet().getEntries().size());
    }

    @Test
    void transferSystemCategoriesCannotBeRenamedDeletedOrUsedForManualEntries() {
        prepareAliceAndBob();
        salary("100");
        service.transfer("bob", money("25"), "");
        Category system = service.wallet().getCategories().stream().filter(Category::isSystem).findFirst().orElseThrow();

        assertThrows(FinanceException.class, () -> service.renameCategory(system.getName(), "Другое"));
        assertThrows(FinanceException.class, () -> service.deleteCategory(system.getName()));
        assertThrows(FinanceException.class,
                () -> service.add(OperationType.EXPENSE, money("1"), system.getName(), null, ""));
    }

    @Test
    void importingSnapshotReplacesOnlyCurrentWallet() {
        prepareAliceAndBob();
        salary("100");
        String originalHash = repository.stored().getAccounts().get("alice").getPasswordHash();
        Wallet replacement = simpleWallet("Новая", "45");

        service.importSnapshot(snapshots.encode("alice", replacement));

        assertEquals(money("45"), all().getBalance());
        assertEquals("Новая", service.wallet().getCategories().get(0).getName());
        assertEquals(originalHash, repository.stored().getAccounts().get("alice").getPasswordHash());
        assertTrue(repository.stored().getAccounts().get("bob").getWallet().getEntries().isEmpty());
    }

    @Test
    void invalidSnapshotCannotPartiallyReplaceWallet() {
        startAlice();
        salary("100");
        Wallet replacement = simpleWallet("Новая", "45");
        replacement.getCategories().clear();

        assertThrows(FinanceException.class, () -> service.importSnapshot(snapshots.encode("alice", replacement)));
        assertEquals(money("100"), all().getBalance());
        assertEquals("Зарплата", service.wallet().getCategories().get(0).getName());
    }

    @Test
    void failedImportSavePreservesOriginalWallet() {
        startAlice();
        salary("100");
        String replacement = snapshots.encode("alice", simpleWallet("Новая", "45"));
        repository.failSaving(true);

        assertThrows(FinanceException.class, () -> service.importSnapshot(replacement));
        assertEquals(money("100"), all().getBalance());
    }

    @Test
    void importingOwnExportPreservesExistingTransferPairs() {
        prepareAliceAndBob();
        salary("100");
        service.transfer("bob", money("25"), "");
        UUID transferId = transferEntry(service.wallet()).getTransferId();
        String snapshot = service.exportSnapshot();

        service.importSnapshot(snapshot);

        assertEquals(transferId, transferEntry(service.wallet()).getTransferId());
        assertEquals(money("75"), all().getBalance());
        StateValidator.validate(repository.stored());
    }

    @Test
    void importCannotRemoveOrEditExistingTransfer() {
        prepareAliceAndBob();
        salary("100");
        service.transfer("bob", money("25"), "");
        Wallet missingTransfer = service.wallet();
        missingTransfer.getEntries().removeIf(entry -> entry.getTransferId() != null);

        assertThrows(FinanceException.class,
                () -> service.importSnapshot(snapshots.encode("alice", missingTransfer)));
        Wallet editedTransfer = service.wallet();
        Entry original = transferEntry(editedTransfer);
        editedTransfer.getEntries().removeIf(entry -> entry.getTransferId() != null);
        editedTransfer.getEntries().add(new Entry(original.getId(), original.getType(), money("24"),
                original.getCategoryId(), original.getDate(), original.getDescription(), original.getTransferId(), "bob"));
        assertThrows(FinanceException.class,
                () -> service.importSnapshot(snapshots.encode("alice", editedTransfer)));
        assertEquals(money("75"), all().getBalance());
        StateValidator.validate(repository.stored());
    }

    @Test
    void importCannotInventANewTransfer() {
        prepareAliceAndBob();
        salary("100");
        Wallet forged = service.wallet();
        UUID categoryId = UUID.randomUUID();
        forged.getCategories().add(new Category(categoryId, Rules.OUTGOING_TRANSFERS, OperationType.EXPENSE, null, true));
        forged.getEntries().add(new Entry(UUID.randomUUID(), OperationType.EXPENSE, money("10"), categoryId,
                FinanceTestSupport.TODAY, "", UUID.randomUUID(), "bob"));

        assertThrows(FinanceException.class, () -> service.importSnapshot(snapshots.encode("alice", forged)));
        assertEquals(money("100"), all().getBalance());
    }

    @Test
    void stateValidatorRejectsBrokenTransferPairsAndDuplicateEntryIds() {
        prepareAliceAndBob();
        salary("100");
        service.transfer("bob", money("25"), "");
        FinanceState brokenPair = repository.stored();
        brokenPair.getAccounts().get("bob").getWallet().getEntries().clear();
        assertThrows(FinanceException.class, () -> StateValidator.validate(brokenPair));
        FinanceState duplicate = repository.stored();
        List<Entry> entries = duplicate.getAccounts().get("alice").getWallet().getEntries();
        entries.add(entries.get(0).copy());
        assertThrows(FinanceException.class, () -> StateValidator.validate(duplicate));
    }

    private void startAlice() {
        service.register("alice", password());
        service.login("alice", password());
    }

    private void prepareAliceAndBob() {
        service.register("alice", password());
        service.register("bob", password());
        service.login("alice", password());
    }

    private void salary(String amount) {
        service.createCategory(OperationType.INCOME, "Зарплата");
        service.add(OperationType.INCOME, money(amount), "Зарплата", null, null);
    }

    private void expenseCategory(String name, String amount) {
        service.createCategory(OperationType.EXPENSE, name);
        service.add(OperationType.EXPENSE, money(amount), name, null, "");
    }

    private Report all() {
        return service.report(Set.of(), null, null);
    }

    private static Entry transferEntry(Wallet wallet) {
        Entry result = wallet.getEntries().stream().filter(entry -> entry.getTransferId() != null).findFirst().orElseThrow();
        assertNotNull(result.getTransferId());
        return result;
    }

    private static Wallet simpleWallet(String name, String amount) {
        UUID category = UUID.randomUUID();
        return new Wallet(List.of(new Category(category, name, OperationType.INCOME, null, false)),
                List.of(new Entry(UUID.randomUUID(), OperationType.INCOME, new BigDecimal(amount).setScale(2),
                        category, FinanceTestSupport.TODAY, "", null, null)));
    }
}
