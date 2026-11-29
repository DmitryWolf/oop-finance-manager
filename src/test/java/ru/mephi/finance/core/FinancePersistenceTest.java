package ru.mephi.finance.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.mephi.finance.core.FinanceTestSupport.money;
import static ru.mephi.finance.core.FinanceTestSupport.password;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.mephi.finance.infra.JsonSnapshotCodec;
import ru.mephi.finance.infra.JsonStateRepository;

class FinancePersistenceTest {
    @TempDir
    Path directory;

    @Test
    void restartAndLoginRestoreCategoriesEntriesBudgetsAndNoSession() {
        Path file = directory.resolve("finance.json");
        UUID originalCategory;
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.register("Alice", password());
            service.login("alice", password());
            service.createCategory(OperationType.INCOME, "Зарплата");
            service.createCategory(OperationType.EXPENSE, "Еда");
            service.setBudget("Еда", money("5000"));
            service.add(OperationType.INCOME, money("63000"), "Зарплата", null, "Зачисление");
            service.add(OperationType.EXPENSE, money("800"), "Еда", FinanceTestSupport.TODAY.minusDays(1), "Покупки");
            originalCategory = service.wallet().getEntries().get(1).getCategoryId();
            service.renameCategory("Еда", "Продукты");
            service.logout();
        }

        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            assertTrue(service.currentLogin().isEmpty());
            service.login("ALICE", password());
            Report report = service.report(Set.of(), null, null);
            assertEquals(money("63000"), report.getIncome());
            assertEquals(money("800"), report.getExpense());
            assertEquals(money("62200"), report.getBalance());
            assertEquals(money("4200"), report.getBudgets().get(0).getRemaining());
            assertEquals("Продукты", report.getBudgets().get(0).getName());
            assertEquals(originalCategory, service.wallet().getEntries().get(1).getCategoryId());
            assertEquals(FinanceTestSupport.TODAY.minusDays(1), service.wallet().getEntries().get(1).getDate());
        }
    }

    @Test
    void transferPairAndRecipientNotificationsSurviveRestart() {
        Path file = directory.resolve("finance.json");
        UUID transferId;
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.register("alice", password());
            service.register("bob", password());
            service.login("alice", password());
            service.createCategory(OperationType.INCOME, "Зарплата");
            service.add(OperationType.INCOME, money("100"), "Зарплата", null, "");
            service.transfer("bob", money("25.50"), "Возврат");
            transferId = service.wallet().getEntries().get(1).getTransferId();
            service.logout();
        }

        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.login("bob", password());
            assertEquals(money("25.50"), service.report(Set.of(), null, null).getBalance());
            assertEquals(transferId, service.wallet().getEntries().get(0).getTransferId());
            assertFalse(service.takeNotifications().isEmpty());
            assertTrue(service.takeNotifications().isEmpty());
            service.logout();
            service.login("alice", password());
            service.importSnapshot(service.exportSnapshot());
            assertEquals(money("74.50"), service.report(Set.of(), null, null).getBalance());
            StateValidator.validate(repository.load());
        }
    }

    @Test
    void jsonSnapshotRestoresWalletWithoutExportingCredentials() {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.register("alice", password());
            service.login("alice", password());
            service.createCategory(OperationType.INCOME, "Зарплата");
            service.add(OperationType.INCOME, money("100"), "Зарплата", null, "");
            String snapshot = service.exportSnapshot();
            assertFalse(snapshot.contains("passwordHash"));
            assertFalse(snapshot.contains("fake:"));
            service.add(OperationType.INCOME, money("25"), "Зарплата", null, "");

            service.importSnapshot(snapshot);

            assertEquals(money("100"), service.report(Set.of(), null, null).getBalance());
            assertEquals(1, service.wallet().getEntries().size());
            service.logout();
            service.login("alice", password());
            assertEquals(money("100"), service.report(Set.of(), null, null).getBalance());
        }
    }

    @Test
    void malformedImportPreservesBothMemoryAndExactFileBytes() throws IOException {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.register("alice", password());
            service.login("alice", password());
            service.createCategory(OperationType.INCOME, "Зарплата");
            service.add(OperationType.INCOME, money("100"), "Зарплата", null, "");
            byte[] originalFile = Files.readAllBytes(file);

            assertThrows(FinanceException.class, () -> service.importSnapshot("{broken"));

            assertEquals(money("100"), service.report(Set.of(), null, null).getBalance());
            assertArrayEquals(originalFile, Files.readAllBytes(file));
        }
    }

    @Test
    void realSnapshotCodecRejectsAnotherUsersWallet() {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceService service = service(repository);
            service.register("alice", password());
            service.register("bob", password());
            service.login("alice", password());
            service.createCategory(OperationType.INCOME, "Зарплата");
            service.add(OperationType.INCOME, money("100"), "Зарплата", null, "");
            String aliceSnapshot = service.exportSnapshot();
            service.logout();
            service.login("bob", password());

            assertThrows(FinanceException.class, () -> service.importSnapshot(aliceSnapshot));

            assertTrue(service.wallet().getEntries().isEmpty());
            service.logout();
            service.login("alice", password());
            assertEquals(money("100"), service.report(Set.of(), null, null).getBalance());
        }
    }

    private static FinanceService service(StateRepository repository) {
        return new FinanceService(repository, new FinanceTestSupport.FakeHasher(),
                new JsonSnapshotCodec(), FinanceTestSupport.CLOCK);
    }
}
