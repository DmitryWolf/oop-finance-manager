package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public final class FinanceService {
    private final StateRepository repository;
    private final PasswordHasher hasher;
    private final SnapshotCodec snapshots;
    private final Clock clock;
    private FinanceState state;
    private String currentLogin;

    public FinanceService(StateRepository repository, PasswordHasher hasher, SnapshotCodec snapshots, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.hasher = Objects.requireNonNull(hasher);
        this.snapshots = Objects.requireNonNull(snapshots);
        this.clock = Objects.requireNonNull(clock);
        state = load();
    }

    public synchronized Optional<String> currentLogin() {
        return Optional.ofNullable(currentLogin);
    }

    public synchronized void register(String login, char[] password) {
        requireGuest();
        String normalized = Rules.login(login);
        Rules.requirePassword(password);
        if (state.getAccounts().containsKey(normalized)) {
            throw new FinanceException("Такой логин уже зарегистрирован.");
        }
        FinanceState next = state.copy();
        next.getAccounts().put(normalized,
                new Account(normalized, hasher.hash(password), new Wallet(), new ArrayList<>()));
        commit(next);
    }

    public synchronized void login(String login, char[] password) {
        requireGuest();
        String normalized = Rules.login(login);
        Rules.requirePassword(password);
        FinanceState loaded = load();
        Account account = loaded.getAccounts().get(normalized);
        if (account == null || !hasher.verify(password, account.getPasswordHash())) {
            throw new FinanceException("Неверный логин или пароль.");
        }
        state = loaded;
        currentLogin = normalized;
    }

    public synchronized void logout() {
        requireUser();
        save();
        currentLogin = null;
    }

    public synchronized void save() {
        repository.save(state.copy());
    }

    public synchronized Wallet wallet() {
        return requireUser().getWallet().copy();
    }

    public synchronized void createCategory(OperationType type, String name) {
        requireUser();
        String normalized = Rules.categoryName(name);
        if (type == null) {
            throw new FinanceException("Укажите тип категории: income или expense.");
        }
        if (Rules.reservedCategory(normalized)) {
            throw new FinanceException("Это название используется для переводов между кошельками.");
        }
        changeWallet(wallet -> {
            ensureUniqueName(wallet, normalized, null);
            wallet.getCategories().add(new Category(UUID.randomUUID(), normalized, type, null, false));
        });
    }

    public synchronized void renameCategory(String oldName, String newName) {
        requireUser();
        String normalized = Rules.categoryName(newName);
        if (Rules.reservedCategory(normalized)) {
            throw new FinanceException("Это название используется для переводов между кошельками.");
        }
        changeWallet(wallet -> {
            Category category = findCategory(wallet, oldName);
            requireEditable(category);
            ensureUniqueName(wallet, normalized, category.getId());
            replaceCategory(wallet, category.withName(normalized));
        });
    }

    public synchronized void deleteCategory(String name) {
        changeWallet(wallet -> {
            Category category = findCategory(wallet, name);
            requireEditable(category);
            if (category.getBudget() != null) {
                throw new FinanceException("Сначала снимите бюджет категории командой budget remove.");
            }
            if (wallet.getEntries().stream().anyMatch(entry -> entry.getCategoryId().equals(category.getId()))) {
                throw new FinanceException("Категорию с операциями удалить нельзя: история должна сохраниться.");
            }
            wallet.getCategories().remove(category);
        });
    }

    public synchronized void setBudget(String name, BigDecimal value) {
        requireUser();
        BigDecimal amount = Rules.requireBudget(value);
        changeWallet(wallet -> {
            Category category = findExpenseCategory(wallet, name);
            replaceCategory(wallet, category.withBudget(amount));
        });
    }

    public synchronized void removeBudget(String name) {
        changeWallet(wallet -> {
            Category category = findExpenseCategory(wallet, name);
            replaceCategory(wallet, category.withBudget(null));
        });
    }

    public synchronized void add(OperationType type, BigDecimal value, String name, LocalDate date, String note) {
        requireUser();
        BigDecimal amount = Rules.requireAmount(value);
        LocalDate operationDate = date == null ? LocalDate.now(clock) : date;
        Rules.requireDate(operationDate);
        String description = Rules.description(note);
        changeWallet(wallet -> {
            Category category = findCategory(wallet, name);
            if (category.isSystem()) {
                throw new FinanceException("Операции в системных категориях создаются командой transfer.");
            }
            if (category.getType() != type) {
                throw new FinanceException("Тип операции не соответствует типу категории.");
            }
            wallet.getEntries().add(new Entry(UUID.randomUUID(), type, amount, category.getId(),
                    operationDate, description, null, null));
        });
    }

    public synchronized void transfer(String recipientLogin, BigDecimal value, String note) {
        Account sender = requireUser();
        String recipientName = Rules.login(recipientLogin);
        BigDecimal amount = Rules.requireAmount(value);
        String description = Rules.description(note);
        if (sender.getLogin().equals(recipientName)) {
            throw new FinanceException("Нельзя переводить деньги самому себе.");
        }
        Account recipient = state.getAccounts().get(recipientName);
        if (recipient == null) {
            throw new FinanceException("Получатель с указанным логином не найден.");
        }
        if (Statistics.balance(sender.getWallet()).compareTo(amount) < 0) {
            throw new FinanceException("Недостаточно средств для перевода.");
        }
        FinanceState next = state.copy();
        Account nextSender = next.getAccounts().get(currentLogin);
        Account nextRecipient = next.getAccounts().get(recipientName);
        UUID transferId = UUID.randomUUID();
        LocalDate date = LocalDate.now(clock);
        Category outgoing = transferCategory(nextSender.getWallet(), OperationType.EXPENSE);
        Category incoming = transferCategory(nextRecipient.getWallet(), OperationType.INCOME);
        nextSender.getWallet().getEntries().add(new Entry(UUID.randomUUID(), OperationType.EXPENSE, amount,
                outgoing.getId(), date, description, transferId, recipientName));
        nextRecipient.getWallet().getEntries().add(new Entry(UUID.randomUUID(), OperationType.INCOME, amount,
                incoming.getId(), date, description, transferId, currentLogin));
        AlertPolicy.update(sender.getWallet(), nextSender);
        AlertPolicy.update(recipient.getWallet(), nextRecipient);
        AlertPolicy.notify(nextSender, "Перевод " + amount.toPlainString() + " отправлен пользователю " + recipientName + ".");
        AlertPolicy.notify(nextRecipient, "Получен перевод " + amount.toPlainString() + " от " + currentLogin + ".");
        commit(next);
    }

    public synchronized Report report(Set<String> categories, LocalDate from, LocalDate to) {
        return Statistics.report(requireUser().getWallet(), categories, from, to);
    }

    public synchronized List<Entry> history(Set<String> categories, LocalDate from, LocalDate to) {
        return Statistics.select(requireUser().getWallet(), categories, from, to);
    }

    public synchronized String exportSnapshot() {
        Account account = requireUser();
        return snapshots.encode(account.getLogin(), account.getWallet().copy());
    }

    public synchronized void importSnapshot(String json) {
        Account account = requireUser();
        Wallet imported = snapshots.decode(currentLogin, json);
        StateValidator.validateWallet(imported);
        checkImportedTransfers(account.getWallet(), imported);
        FinanceState next = state.copy();
        Account replacement = new Account(currentLogin, account.getPasswordHash(),
                imported.copy(), account.getNotifications());
        next.getAccounts().put(currentLogin, replacement);
        AlertPolicy.update(account.getWallet(), replacement);
        commit(next);
    }

    public synchronized List<String> takeNotifications() {
        if (currentLogin == null || requireUser().getNotifications().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> notifications = new ArrayList<>(requireUser().getNotifications());
        FinanceState next = state.copy();
        next.getAccounts().get(currentLogin).getNotifications().clear();
        commit(next);
        return Collections.unmodifiableList(notifications);
    }

    private FinanceState load() {
        FinanceState loaded = repository.load();
        StateValidator.validate(loaded);
        return loaded.copy();
    }

    private Account requireUser() {
        if (currentLogin == null) {
            throw new FinanceException("Сначала войдите командой login или зарегистрируйтесь командой register.");
        }
        return state.getAccounts().get(currentLogin);
    }

    private void requireGuest() {
        if (currentLogin != null) {
            throw new FinanceException("Сначала выйдите из текущего аккаунта командой logout.");
        }
    }

    private void changeWallet(Consumer<Wallet> action) {
        Account before = requireUser();
        FinanceState next = state.copy();
        Account after = next.getAccounts().get(currentLogin);
        action.accept(after.getWallet());
        AlertPolicy.update(before.getWallet(), after);
        commit(next);
    }

    private void commit(FinanceState next) {
        StateValidator.validate(next);
        repository.save(next.copy());
        state = next;
    }

    private static Category findCategory(Wallet wallet, String name) {
        String key = Rules.categoryKey(name);
        return wallet.getCategories().stream()
                .filter(category -> Rules.categoryKey(category.getName()).equals(key)).findFirst()
                .orElseThrow(() -> new FinanceException("Категория не найдена: " + name + "."));
    }

    private static Category findExpenseCategory(Wallet wallet, String name) {
        Category category = findCategory(wallet, name);
        if (category.getType() != OperationType.EXPENSE) {
            throw new FinanceException("Бюджет можно установить только для категории расходов.");
        }
        return category;
    }

    private static void ensureUniqueName(Wallet wallet, String name, UUID except) {
        String key = Rules.categoryKey(name);
        if (wallet.getCategories().stream().anyMatch(category ->
                !category.getId().equals(except) && Rules.categoryKey(category.getName()).equals(key))) {
            throw new FinanceException("Категория с таким названием уже существует.");
        }
    }

    private static void requireEditable(Category category) {
        if (category.isSystem()) {
            throw new FinanceException("Системные категории переводов нельзя переименовывать или удалять.");
        }
    }

    private static void replaceCategory(Wallet wallet, Category replacement) {
        wallet.getCategories().replaceAll(category ->
                category.getId().equals(replacement.getId()) ? replacement : category);
    }

    private static Category transferCategory(Wallet wallet, OperationType type) {
        for (Category category : wallet.getCategories()) {
            if (category.isSystem() && category.getType() == type) {
                return category;
            }
        }
        String name = type == OperationType.INCOME ? Rules.INCOMING_TRANSFERS : Rules.OUTGOING_TRANSFERS;
        Category category = new Category(UUID.randomUUID(), name, type, null, true);
        wallet.getCategories().add(category);
        return category;
    }

    private static void checkImportedTransfers(Wallet before, Wallet imported) {
        Map<UUID, Entry> existing = new HashMap<>();
        before.getEntries().stream().filter(entry -> entry.getTransferId() != null)
                .forEach(entry -> existing.put(entry.getId(), entry));
        for (Entry entry : imported.getEntries()) {
            if (entry.getTransferId() != null && !entry.sameContent(existing.remove(entry.getId()))) {
                throw new FinanceException("Импорт не может создавать или изменять переводы между пользователями.");
            }
        }
        if (!existing.isEmpty()) {
            throw new FinanceException("Снимок не содержит все существующие переводы. Их удаление запрещено.");
        }
        Map<UUID, Category> system = new HashMap<>();
        before.getCategories().stream().filter(Category::isSystem)
                .forEach(category -> system.put(category.getId(), category));
        for (Category category : imported.getCategories()) {
            if (category.isSystem()) {
                Category old = system.remove(category.getId());
                if (old == null || old.getType() != category.getType() || !old.getName().equals(category.getName())) {
                    throw new FinanceException("Импорт изменяет системные категории переводов.");
                }
            }
        }
        if (!system.isEmpty()) {
            throw new FinanceException("Импорт удаляет системные категории переводов.");
        }
    }
}
