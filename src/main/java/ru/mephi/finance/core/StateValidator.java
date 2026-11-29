package ru.mephi.finance.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class StateValidator {
    private StateValidator() {
    }

    public static void validate(FinanceState state) {
        require(state != null && state.getAccounts() != null, "Не задано состояние приложения.");
        require(state.getAccounts().size() <= 10000, "Слишком много пользователей.");
        Set<UUID> entryIds = new HashSet<>();
        Map<UUID, List<OwnedEntry>> transfers = new HashMap<>();
        for (Map.Entry<String, Account> item : state.getAccounts().entrySet()) {
            Account account = item.getValue();
            require(account != null, "Отсутствуют данные пользователя.");
            require(Objects.equals(item.getKey(), account.getLogin())
                    && Rules.login(account.getLogin()).equals(account.getLogin()), "Повреждён логин пользователя.");
            String hash = account.getPasswordHash();
            require(hash != null && !hash.isBlank() && hash.length() <= 512, "Повреждены данные авторизации.");
            validateWallet(account.getWallet());
            require(account.getNotifications() != null && account.getNotifications().size() <= 1000,
                    "Повреждена очередь уведомлений.");
            for (String message : account.getNotifications()) {
                require(message != null && !message.isBlank() && message.length() <= 1000
                        && message.codePoints().noneMatch(Character::isISOControl), "Повреждено уведомление.");
            }
            for (Entry entry : account.getWallet().getEntries()) {
                require(entryIds.add(entry.getId()), "Повторяется идентификатор операции.");
                if (entry.getTransferId() != null) {
                    require(!account.getLogin().equals(entry.getCounterparty()), "Нельзя переводить самому себе.");
                    require(state.getAccounts().containsKey(entry.getCounterparty()), "Получатель перевода не найден.");
                    transfers.computeIfAbsent(entry.getTransferId(), key -> new ArrayList<>())
                            .add(new OwnedEntry(account.getLogin(), entry));
                }
            }
        }
        transfers.values().forEach(StateValidator::validateTransferPair);
    }

    public static void validateWallet(Wallet wallet) {
        require(wallet != null && wallet.getCategories() != null && wallet.getEntries() != null,
                "Отсутствует кошелёк.");
        require(wallet.getCategories().size() <= 10000 && wallet.getEntries().size() <= 100000,
                "Превышен допустимый размер кошелька.");
        Map<UUID, Category> categories = new HashMap<>();
        Set<String> names = new HashSet<>();
        for (Category category : wallet.getCategories()) {
            require(category != null && category.getId() != null && category.getType() != null,
                    "Повреждены данные категории.");
            require(Rules.categoryName(category.getName()).equals(category.getName()), "Некорректное название категории.");
            require(categories.putIfAbsent(category.getId(), category) == null
                    && names.add(Rules.categoryKey(category.getName())), "Категории повторяются.");
            if (category.getBudget() != null) {
                require(category.getType() == OperationType.EXPENSE, "Бюджет разрешён только для расходов.");
                Rules.requireBudget(category.getBudget());
            }
            if (category.isSystem()) {
                String expected = category.getType() == OperationType.INCOME
                        ? Rules.INCOMING_TRANSFERS : Rules.OUTGOING_TRANSFERS;
                require(expected.equals(category.getName()), "Изменена системная категория переводов.");
            } else {
                require(!Rules.reservedCategory(category.getName()), "Название зарезервировано для переводов.");
            }
        }
        Set<UUID> ids = new HashSet<>();
        Set<UUID> transferIds = new HashSet<>();
        for (Entry entry : wallet.getEntries()) {
            require(entry != null && entry.getId() != null && entry.getType() != null && ids.add(entry.getId()),
                    "Отсутствует или повторяется идентификатор операции.");
            Rules.requireAmount(entry.getAmount());
            Rules.requireDate(entry.getDate());
            require(entry.getDescription() != null, "Отсутствует описание операции.");
            Rules.description(entry.getDescription());
            Category category = categories.get(entry.getCategoryId());
            require(category != null && category.getType() == entry.getType(), "Неверная категория операции.");
            boolean transfer = entry.getTransferId() != null;
            require(transfer == (entry.getCounterparty() != null) && transfer == category.isSystem(),
                    "Повреждены данные перевода.");
            if (transfer) {
                require(transferIds.add(entry.getTransferId()), "Перевод повторяется в кошельке.");
                require(Rules.login(entry.getCounterparty()).equals(entry.getCounterparty()),
                        "Неверный логин участника перевода.");
            }
        }
    }

    private static void validateTransferPair(List<OwnedEntry> pair) {
        require(pair.size() == 2, "Перевод должен иметь расход и доход в двух кошельках.");
        OwnedEntry left = pair.get(0);
        OwnedEntry right = pair.get(1);
        require(!left.owner.equals(right.owner) && left.entry.getType() != right.entry.getType()
                && left.owner.equals(right.entry.getCounterparty())
                && right.owner.equals(left.entry.getCounterparty())
                && left.entry.getAmount().compareTo(right.entry.getAmount()) == 0
                && left.entry.getDate().equals(right.entry.getDate())
                && left.entry.getDescription().equals(right.entry.getDescription()), "Стороны перевода не согласованы.");
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new FinanceException(message);
        }
    }

    private static final class OwnedEntry {
        private final String owner;
        private final Entry entry;

        private OwnedEntry(String owner, Entry entry) {
            this.owner = owner;
            this.entry = entry;
        }
    }
}
