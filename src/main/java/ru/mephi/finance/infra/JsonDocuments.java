package ru.mephi.finance.infra;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ru.mephi.finance.core.Account;
import ru.mephi.finance.core.Category;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.FinanceState;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Rules;
import ru.mephi.finance.core.Wallet;

final class JsonDocuments {
    static final int MAX_CHARACTERS = 8 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private JsonDocuments() {
    }

    static JsonElement parse(String source) {
        if (source == null || source.length() > MAX_CHARACTERS || source.isBlank()) {
            throw new IllegalArgumentException();
        }
        try (JsonReader reader = new JsonReader(new StringReader(source))) {
            reader.setLenient(false);
            JsonElement result = readElement(reader, 0);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Invalid JSON", exception);
        }
    }

    static String print(JsonElement document) {
        String result = GSON.toJson(document) + System.lineSeparator();
        if (result.length() > MAX_CHARACTERS) {
            throw new IllegalArgumentException();
        }
        return result;
    }

    static JsonObject encodeState(FinanceState state) {
        JsonObject document = new JsonObject();
        document.addProperty("schemaVersion", 1);
        JsonArray accounts = new JsonArray();
        for (Map.Entry<String, Account> item : state.getAccounts().entrySet()) {
            Account account = item.getValue();
            if (!item.getKey().equals(account.getLogin())) {
                throw new IllegalArgumentException();
            }
            JsonObject value = new JsonObject();
            value.addProperty("login", account.getLogin());
            value.addProperty("passwordHash", account.getPasswordHash());
            value.add("wallet", encodeWallet(account.getWallet()));
            JsonArray notifications = new JsonArray();
            account.getNotifications().forEach(notifications::add);
            value.add("notifications", notifications);
            accounts.add(value);
        }
        document.add("accounts", accounts);
        return document;
    }

    static FinanceState decodeState(JsonElement element) {
        JsonObject document = object(element, "schemaVersion", "accounts");
        requireVersion(document);
        Map<String, Account> accounts = new LinkedHashMap<>();
        for (JsonElement item : array(document.get("accounts"))) {
            JsonObject value = object(item, "login", "passwordHash", "wallet", "notifications");
            String login = text(value.get("login"));
            List<String> notifications = new ArrayList<>();
            for (JsonElement notification : array(value.get("notifications"))) {
                notifications.add(text(notification));
            }
            Account account = new Account(login, text(value.get("passwordHash")),
                    decodeWallet(value.get("wallet")), notifications);
            if (accounts.putIfAbsent(login, account) != null) {
                throw new IllegalArgumentException();
            }
        }
        return new FinanceState(accounts);
    }

    static JsonObject encodeWallet(Wallet wallet) {
        JsonObject result = new JsonObject();
        JsonArray categories = new JsonArray();
        for (Category category : wallet.getCategories()) {
            JsonObject value = new JsonObject();
            value.addProperty("id", category.getId().toString());
            value.addProperty("name", category.getName());
            value.addProperty("type", category.getType().name());
            value.addProperty("budget", category.getBudget());
            value.addProperty("system", category.isSystem());
            categories.add(value);
        }
        result.add("categories", categories);
        JsonArray entries = new JsonArray();
        for (Entry entry : wallet.getEntries()) {
            JsonObject value = new JsonObject();
            value.addProperty("id", entry.getId().toString());
            value.addProperty("type", entry.getType().name());
            value.addProperty("amount", entry.getAmount());
            value.addProperty("categoryId", entry.getCategoryId().toString());
            value.addProperty("date", entry.getDate().toString());
            value.addProperty("description", entry.getDescription());
            value.addProperty("transferId", entry.getTransferId() == null ? null : entry.getTransferId().toString());
            value.addProperty("counterparty", entry.getCounterparty());
            entries.add(value);
        }
        result.add("entries", entries);
        return result;
    }

    static Wallet decodeWallet(JsonElement element) {
        JsonObject wallet = object(element, "categories", "entries");
        List<Category> categories = new ArrayList<>();
        for (JsonElement item : array(wallet.get("categories"))) {
            JsonObject value = object(item, "id", "name", "type", "budget", "system");
            BigDecimal budget = value.get("budget").isJsonNull()
                    ? null : Rules.requireBudget(number(value.get("budget")));
            categories.add(new Category(uuid(value.get("id")), text(value.get("name")),
                    operation(value.get("type")), budget, flag(value.get("system"))));
        }
        List<Entry> entries = new ArrayList<>();
        for (JsonElement item : array(wallet.get("entries"))) {
            JsonObject value = object(item, "id", "type", "amount", "categoryId", "date",
                    "description", "transferId", "counterparty");
            UUID transferId = value.get("transferId").isJsonNull() ? null : uuid(value.get("transferId"));
            String counterparty = value.get("counterparty").isJsonNull() ? null : text(value.get("counterparty"));
            entries.add(new Entry(uuid(value.get("id")), operation(value.get("type")),
                    Rules.requireAmount(number(value.get("amount"))), uuid(value.get("categoryId")), date(value.get("date")),
                    text(value.get("description")), transferId, counterparty));
        }
        return new Wallet(categories, entries);
    }

    static JsonObject object(JsonElement element, String... fields) {
        if (element == null || !element.isJsonObject() || !element.getAsJsonObject().keySet().equals(Set.of(fields))) {
            throw new IllegalArgumentException();
        }
        return element.getAsJsonObject();
    }

    static String text(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException();
        }
        return element.getAsString();
    }

    static void requireVersion(JsonObject document) {
        if (number(document.get("schemaVersion")).intValueExact() != 1) {
            throw new IllegalArgumentException();
        }
    }

    private static JsonArray array(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            throw new IllegalArgumentException();
        }
        return element.getAsJsonArray();
    }

    private static BigDecimal number(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException();
        }
        return element.getAsBigDecimal();
    }

    private static boolean flag(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException();
        }
        return element.getAsBoolean();
    }

    private static OperationType operation(JsonElement element) {
        return OperationType.valueOf(text(element));
    }

    private static UUID uuid(JsonElement element) {
        String value = text(element);
        UUID result = UUID.fromString(value);
        if (!result.toString().equals(value)) {
            throw new IllegalArgumentException();
        }
        return result;
    }

    private static LocalDate date(JsonElement element) {
        String value = text(element);
        LocalDate result = LocalDate.parse(value);
        if (!result.toString().equals(value)) {
            throw new IllegalArgumentException();
        }
        return result;
    }

    private static JsonElement readElement(JsonReader reader, int depth) throws IOException {
        if (depth > 32) {
            throw new IllegalArgumentException();
        }
        switch (reader.peek()) {
            case BEGIN_OBJECT:
                JsonObject object = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (object.has(name)) {
                        throw new IllegalArgumentException();
                    }
                    object.add(name, readElement(reader, depth + 1));
                }
                reader.endObject();
                return object;
            case BEGIN_ARRAY:
                JsonArray array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    array.add(readElement(reader, depth + 1));
                }
                reader.endArray();
                return array;
            case STRING:
                return new JsonPrimitive(reader.nextString());
            case NUMBER:
                return new JsonPrimitive(new BigDecimal(reader.nextString()));
            case BOOLEAN:
                return new JsonPrimitive(reader.nextBoolean());
            case NULL:
                reader.nextNull();
                return JsonNull.INSTANCE;
            default:
                throw new IllegalArgumentException();
        }
    }
}
