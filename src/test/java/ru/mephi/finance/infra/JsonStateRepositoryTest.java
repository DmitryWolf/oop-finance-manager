package ru.mephi.finance.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mephi.finance.core.Category;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.FinanceState;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Rules;
import ru.mephi.finance.core.Wallet;

class JsonStateRepositoryTest {
    @TempDir
    Path directory;

    @Test
    void missingFileProducesAnEmptyStateWithoutResettingAnyFile() {
        Path file = directory.resolve("nested/finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            assertTrue(repository.load().getAccounts().isEmpty());
            assertFalse(Files.exists(file));
        }
    }

    @Test
    void emptyStateRoundTripsThroughADurableFile() {
        try (JsonStateRepository repository = new JsonStateRepository(directory.resolve("x"))) {
            repository.save(new FinanceState());
            assertTrue(repository.load().getAccounts().isEmpty());
        }
    }

    @Test
    void restartRestoresAllUsersTheirWalletsHashesAndNotifications() {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            repository.save(InfraFixtures.state());
        }
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            FinanceState restored = repository.load();
            assertEquals(2, restored.getAccounts().size());
            assertEquals("fake-hash-alice", restored.getAccounts().get("alice").getPasswordHash());
            assertEquals("fake-hash-bob", restored.getAccounts().get("bob").getPasswordHash());
            assertEquals("Уведомление", restored.getAccounts().get("alice").getNotifications().get(0));
            assertEquals(new BigDecimal("800.25"), restored.getAccounts().get("alice")
                    .getWallet().getEntries().get(1).getAmount());
            assertTrue(restored.getAccounts().get("bob").getWallet().getEntries().isEmpty());
        }
    }

    @Test
    void transferPairsRemainLinkedAfterAStateRoundTrip() {
        FinanceState state = stateWithTransfer();
        try (JsonStateRepository repository = new JsonStateRepository(directory.resolve("finance.json"))) {
            repository.save(state);
            FinanceState restored = repository.load();
            Entry sent = restored.getAccounts().get("alice").getWallet().getEntries().get(2);
            Entry received = restored.getAccounts().get("bob").getWallet().getEntries().get(0);
            assertEquals(sent.getTransferId(), received.getTransferId());
            assertEquals(sent.getAmount(), received.getAmount());
            assertEquals("bob", sent.getCounterparty());
            assertEquals("alice", received.getCounterparty());
            assertEquals(OperationType.EXPENSE, sent.getType());
            assertEquals(OperationType.INCOME, received.getType());
        }
    }

    @Test
    void refusesToPersistHalfOfATransferAndPreservesThePreviousState() throws IOException {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            repository.save(InfraFixtures.state());
            String before = Files.readString(file);
            FinanceState incomplete = stateWithTransfer();
            incomplete.getAccounts().get("bob").getWallet().getEntries().clear();
            assertThrows(FinanceException.class, () -> repository.save(incomplete));
            assertEquals(before, Files.readString(file));
        }
    }

    @Test
    void loadingReturnsIndependentMutableState() {
        try (JsonStateRepository repository = new JsonStateRepository(directory.resolve("finance.json"))) {
            repository.save(InfraFixtures.state());
            FinanceState first = repository.load();
            first.getAccounts().get("alice").getWallet().getEntries().clear();
            first.getAccounts().get("alice").getNotifications().clear();
            assertEquals(2, repository.load().getAccounts().get("alice").getWallet().getEntries().size());
            assertEquals(1, repository.load().getAccounts().get("alice").getNotifications().size());
        }
    }

    @Test
    void secondInstanceCannotAccessTheLockedState() {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository first = new JsonStateRepository(file)) {
            assertThrows(FinanceException.class, () -> new JsonStateRepository(file));
            first.save(InfraFixtures.state());
        }
        try (JsonStateRepository next = new JsonStateRepository(file)) {
            assertEquals(2, next.load().getAccounts().size());
        }
    }

    @Test
    void closeIsIdempotentAndFurtherOperationsAreRejected() {
        JsonStateRepository repository = new JsonStateRepository(directory.resolve("finance.json"));
        repository.close();
        repository.close();
        assertThrows(FinanceException.class, repository::load);
        assertThrows(FinanceException.class, () -> repository.save(InfraFixtures.state()));
    }

    @Test
    void failedFilesystemWriteDoesNotDamageTheLastSnapshot() throws IOException {
        Path originalDirectory = Files.createDirectory(directory.resolve("original"));
        Path file = originalDirectory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            repository.save(InfraFixtures.state());
            String original = Files.readString(file);
            Path movedDirectory = directory.resolve("moved");
            Files.move(originalDirectory, movedDirectory);
            assertThrows(FinanceException.class, () -> repository.save(new FinanceState()));
            assertEquals(original, Files.readString(movedDirectory.resolve("finance.json")));
        }
    }

    @Test
    void successfulReplacementLeavesNoTemporaryFiles() throws IOException {
        try (JsonStateRepository repository = new JsonStateRepository(directory.resolve("finance.json"))) {
            repository.save(InfraFixtures.state());
            repository.save(InfraFixtures.state());
            try (Stream<Path> files = Files.list(directory)) {
                assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "null", "[]", "{", "{} {}", "{unquoted:1}",
            "{\"schemaVersion\":1,\"schemaVersion\":1,\"accounts\":[]}"})
    void malformedFilesAreNeverSilentlyReset(String content) throws IOException {
        Path file = directory.resolve("finance.json");
        Files.writeString(file, content);
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            assertThrows(FinanceException.class, repository::load);
            assertEquals(content, Files.readString(file));
        }
    }

    @ParameterizedTest(name = "Повреждение хранилища: {0}")
    @MethodSource("corruptions")
    void invalidStateIsRejectedWithoutDisclosingCredentialsOrChangingTheFile(
            String description, Consumer<JsonObject> mutation) throws IOException {
        Path file = directory.resolve("finance.json");
        try (JsonStateRepository repository = new JsonStateRepository(file)) {
            repository.save(InfraFixtures.state());
            JsonObject document = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            mutation.accept(document);
            String corrupted = document.toString();
            Files.writeString(file, corrupted);
            FinanceException exception = assertThrows(FinanceException.class, repository::load);
            assertFalse(exception.getMessage().contains("fake-hash"));
            assertFalse(exception.getMessage().contains("alice"));
            assertEquals(corrupted, Files.readString(file));
        }
    }

    static Stream<Arguments> corruptions() {
        return Stream.of(
                corruption("неподдерживаемая версия", root -> root.addProperty("schemaVersion", 2)),
                corruption("неизвестное поле", root -> root.addProperty("session", "alice")),
                corruption("повтор пользователя", root -> root.getAsJsonArray("accounts").add(account(root).deepCopy())),
                corruption("неканонический логин", root -> account(root).addProperty("login", "Alice")),
                corruption("пустой hash", root -> account(root).addProperty("passwordHash", "")),
                corruption("нет hash", root -> account(root).remove("passwordHash")),
                corruption("wallet не объект", root -> account(root).addProperty("wallet", 0)),
                corruption("уведомления не массив", root -> account(root).addProperty("notifications", "text")),
                corruption("уведомление не строка", root -> account(root).getAsJsonArray("notifications").add(12))
        );
    }

    private static Arguments corruption(String description, Consumer<JsonObject> mutation) {
        return Arguments.of(description, mutation);
    }

    private static JsonObject account(JsonObject document) {
        return document.getAsJsonArray("accounts").get(0).getAsJsonObject();
    }

    private static FinanceState stateWithTransfer() {
        FinanceState state = InfraFixtures.state();
        UUID senderCategory = UUID.randomUUID();
        UUID recipientCategory = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        Wallet sender = state.getAccounts().get("alice").getWallet();
        Wallet recipient = state.getAccounts().get("bob").getWallet();
        sender.getCategories().add(new Category(senderCategory, Rules.OUTGOING_TRANSFERS,
                OperationType.EXPENSE, null, true));
        recipient.getCategories().add(new Category(recipientCategory, Rules.INCOMING_TRANSFERS,
                OperationType.INCOME, null, true));
        sender.getEntries().add(new Entry(UUID.randomUUID(), OperationType.EXPENSE, new BigDecimal("50.00"),
                senderCategory, InfraFixtures.DATE, "Перевод", transferId, "bob"));
        recipient.getEntries().add(new Entry(UUID.randomUUID(), OperationType.INCOME, new BigDecimal("50.00"),
                recipientCategory, InfraFixtures.DATE, "Перевод", transferId, "alice"));
        return state;
    }
}
