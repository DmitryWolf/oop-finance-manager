package ru.mephi.finance.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.Wallet;

class JsonSnapshotCodecTest {
    private final JsonSnapshotCodec codec = new JsonSnapshotCodec();

    @Test
    void roundTripPreservesExactMoneyDatesCategoryIdsAndDescriptions() {
        String json = codec.encode("alice", InfraFixtures.wallet());
        Wallet restored = codec.decode("alice", json);

        assertEquals(2, restored.getCategories().size());
        assertEquals(new BigDecimal("4000.00"), restored.getCategories().get(1).getBudget());
        assertNull(restored.getCategories().get(0).getBudget());
        Entry expense = restored.getEntries().get(1);
        assertEquals(new BigDecimal("800.25"), expense.getAmount());
        assertEquals(InfraFixtures.EXPENSE_CATEGORY, expense.getCategoryId());
        assertEquals(InfraFixtures.DATE, expense.getDate());
        assertEquals("Покупки", expense.getDescription());
        assertNull(expense.getTransferId());
        assertNull(expense.getCounterparty());
        assertTrue(JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("wallet")
                .getAsJsonArray("entries").get(1).getAsJsonObject().get("amount").getAsJsonPrimitive().isNumber());
    }

    @Test
    void snapshotContainsOnlyOwnerAndWalletWithoutAccountCredentials() {
        String json = codec.encode("alice", InfraFixtures.wallet());

        assertFalse(json.contains("password"));
        assertFalse(json.contains("accounts"));
        assertFalse(json.contains("notifications"));
        assertEquals(3, JsonParser.parseString(json).getAsJsonObject().size());
    }

    @Test
    void foreignOwnerCannotImportTheSnapshot() {
        String json = codec.encode("alice", InfraFixtures.wallet());

        FinanceException exception = assertThrows(FinanceException.class, () -> codec.decode("bob", json));

        assertTrue(exception.getMessage().contains("другому пользователю"));
    }

    @Test
    void emptyWalletCanBeExportedAndRestored() {
        Wallet restored = codec.decode("alice", codec.encode("alice", new Wallet()));

        assertTrue(restored.getCategories().isEmpty());
        assertTrue(restored.getEntries().isEmpty());
    }

    @Test
    void normalizesNumericMoneyToTwoDecimalPlacesWithoutRounding() {
        JsonObject document = JsonParser.parseString(codec.encode("alice", InfraFixtures.wallet())).getAsJsonObject();
        entry(document).addProperty("amount", 10);
        wallet(document).getAsJsonArray("categories").get(1).getAsJsonObject().addProperty("budget", 20);

        Wallet restored = codec.decode("alice", document.toString());

        assertEquals(new BigDecimal("10.00"), restored.getEntries().get(0).getAmount());
        assertEquals(new BigDecimal("20.00"), restored.getCategories().get(1).getBudget());
    }

    @Test
    void duplicateObjectKeysAndTrailingDocumentsAreRejected() {
        String valid = codec.encode("alice", InfraFixtures.wallet());
        String duplicate = valid.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"schemaVersion\": 1");

        assertThrows(FinanceException.class, () -> codec.decode("alice", duplicate));
        assertThrows(FinanceException.class, () -> codec.decode("alice", valid + "{}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "null", "[]", "{", "{unquoted:1}", "{\"a\":NaN}", "{\"a\":Infinity}"})
    void rejectsMalformedAndNonObjectSnapshots(String json) {
        assertThrows(FinanceException.class, () -> codec.decode("alice", json));
    }

    @ParameterizedTest(name = "Некорректный снимок: {0}")
    @MethodSource("invalidWallets")
    void validatesTheWholeSnapshotBeforeReturningAWallet(String description, Consumer<JsonObject> mutation) {
        JsonObject document = JsonParser.parseString(codec.encode("alice", InfraFixtures.wallet())).getAsJsonObject();
        mutation.accept(document);

        assertThrows(FinanceException.class, () -> codec.decode("alice", document.toString()));
    }

    static Stream<Arguments> invalidWallets() {
        return Stream.of(
                invalid("новая версия", root -> root.addProperty("schemaVersion", 2)),
                invalid("версия строкой", root -> root.addProperty("schemaVersion", "1")),
                invalid("неизвестное поле", root -> root.addProperty("passwordHash", "unexpected")),
                invalid("нет кошелька", root -> root.remove("wallet")),
                invalid("нет записей", root -> wallet(root).remove("entries")),
                invalid("неизвестное поле категории", root -> category(root).addProperty("extra", true)),
                invalid("неверный UUID", root -> category(root).addProperty("id", "1-1-1-1-1")),
                invalid("UUID в неканоническом регистре", root -> category(root)
                        .addProperty("id", InfraFixtures.INCOME_CATEGORY.toString().toUpperCase(java.util.Locale.ROOT))),
                invalid("повтор категории", root -> wallet(root).getAsJsonArray("categories").add(category(root).deepCopy())),
                invalid("неизвестная категория записи", root -> entry(root).addProperty("categoryId", UUID.randomUUID().toString())),
                invalid("повтор операции", root -> wallet(root).getAsJsonArray("entries").add(entry(root).deepCopy())),
                invalid("сумма строкой", root -> entry(root).addProperty("amount", "10.00")),
                invalid("нулевая сумма", root -> entry(root).addProperty("amount", 0)),
                invalid("отрицательная сумма", root -> entry(root).addProperty("amount", -1)),
                invalid("лишняя точность", root -> entry(root).addProperty("amount", new BigDecimal("1.001"))),
                invalid("слишком большая сумма", root -> entry(root).addProperty("amount", new BigDecimal("1000000000001"))),
                invalid("описание null", root -> entry(root).add("description", JsonNull.INSTANCE)),
                invalid("описание с управлением", root -> entry(root).addProperty("description", "line\nline")),
                invalid("неверная дата", root -> entry(root).addProperty("date", "2026-02-30")),
                invalid("дата вне диапазона", root -> entry(root).addProperty("date", "1899-12-31")),
                invalid("неполные данные перевода", root -> entry(root).addProperty("counterparty", "bob")),
                invalid("boolean строкой", root -> category(root).addProperty("system", "false")),
                invalid("неизвестный тип", root -> entry(root).addProperty("type", "TRANSFER"))
        );
    }

    @Test
    void rejectsOversizedAndExcessivelyNestedInput() {
        String oversized = " ".repeat(JsonDocuments.MAX_CHARACTERS + 1);
        String nested = "[".repeat(40) + "0" + "]".repeat(40);

        assertThrows(FinanceException.class, () -> codec.decode("alice", oversized));
        assertThrows(FinanceException.class, () -> codec.decode("alice", nested));
    }

    private static Arguments invalid(String description, Consumer<JsonObject> mutation) {
        return Arguments.of(description, mutation);
    }

    private static JsonObject wallet(JsonObject root) {
        return root.getAsJsonObject("wallet");
    }

    private static JsonObject category(JsonObject root) {
        return wallet(root).getAsJsonArray("categories").get(0).getAsJsonObject();
    }

    private static JsonObject entry(JsonObject root) {
        return wallet(root).getAsJsonArray("entries").get(0).getAsJsonObject();
    }
}
