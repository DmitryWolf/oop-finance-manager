package ru.mephi.finance.cli;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mephi.finance.core.Entry;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.core.FinanceState;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.PasswordHasher;
import ru.mephi.finance.core.StateRepository;
import ru.mephi.finance.infra.JsonSnapshotCodec;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleAppTest {
    @TempDir
    Path temporary;

    private MemoryRepository repository;
    private FinanceService service;
    private JsonSnapshotCodec snapshots;

    @BeforeEach
    void setUp() {
        repository = new MemoryRepository();
        snapshots = new JsonSnapshotCodec();
        service = new FinanceService(repository, new TestPasswordHasher(), snapshots,
                Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void registersWithoutLoggingInAndReadsPasswordLinesBeforeCommands() {
        String output = run("register Alice\nsecret-pass\nsecret-pass\nuser\nlogin alice\nsecret-pass\nuser\nexit\n");

        assertEquals("alice", service.currentLogin().orElseThrow());
        assertEquals(1, repository.state.getAccounts().size());
        assertTrue(output.contains("Вход не выполнен."));
        assertTrue(output.contains("Текущий пользователь: alice"));
        assertFalse(output.contains("secret-pass"));
        assertFalse(output.contains("Неизвестная команда"));
    }

    @Test
    void rejectsMismatchedPasswordsAndContinues() {
        String output = run("register alice\nsecret-one\nsecret-two\nhelp\nexit\n");

        assertTrue(output.contains("Пароли не совпадают."));
        assertTrue(output.contains("report-file"));
        assertTrue(repository.state.getAccounts().isEmpty());
    }

    @Test
    void doesNotAcceptAPasswordAsACommandArgument() {
        String output = run("register alice secret-pass\nlogin alice secret-pass\nhelp\nexit\n");

        assertTrue(output.contains("Формат команды: register <логин>"));
        assertTrue(output.contains("Формат команды: login <логин>"));
        assertFalse(output.contains("Пароль: "));
        assertFalse(output.contains("secret-pass"));
        assertTrue(repository.state.getAccounts().isEmpty());
    }

    @Test
    void clearsPasswordArraysAfterRegistrationAndLogin() {
        char[] first = "secret-pass".toCharArray();
        char[] repeated = "secret-pass".toCharArray();
        char[] login = "secret-pass".toCharArray();
        Deque<char[]> answers = new ArrayDeque<>(List.of(first, repeated, login));
        StringWriter captured = new StringWriter();
        ConsoleApp app = new ConsoleApp(service,
                new StringReader("register alice\nlogin alice\nexit\n"), new PrintWriter(captured),
                prompt -> answers.removeFirst());

        app.run();

        assertArrayEquals(new char[first.length], first);
        assertArrayEquals(new char[repeated.length], repeated);
        assertArrayEquals(new char[login.length], login);
        assertEquals("alice", service.currentLogin().orElseThrow());
    }

    @Test
    void clearsPasswordArraysWhenConfirmationFails() {
        char[] first = "secret-one".toCharArray();
        char[] repeated = "secret-two".toCharArray();
        Deque<char[]> answers = new ArrayDeque<>(List.of(first, repeated));
        ConsoleApp app = new ConsoleApp(service, new StringReader("register alice\nexit\n"),
                new PrintWriter(new StringWriter()), prompt -> answers.removeFirst());

        app.run();

        assertArrayEquals(new char[first.length], first);
        assertArrayEquals(new char[repeated.length], repeated);
        assertTrue(repository.state.getAccounts().isEmpty());
    }

    @Test
    void savesAndCancelsRegistrationOnEofDuringPasswordConfirmation() {
        String output = run("register alice\nsecret-pass\n");

        assertTrue(repository.state.getAccounts().isEmpty());
        assertEquals(1, repository.saves);
        assertTrue(output.contains("Данные сохранены. Работа завершена."));
    }

    @Test
    void savesBothOnExitAndOnEof() {
        int before = repository.saves;
        run("exit\n");
        assertEquals(before + 1, repository.saves);

        run("");
        assertEquals(before + 2, repository.saves);
    }

    @Test
    void reportsFailureInsteadOfClaimingAnUnsuccessfulExitSave() {
        repository.failNext = true;
        StringWriter captured = new StringWriter();
        ConsoleApp app = new ConsoleApp(service, new StringReader("exit\n"), new PrintWriter(captured));

        assertThrows(FinanceException.class, app::run);
        assertFalse(captured.toString().contains("Данные сохранены."));
    }

    @Test
    void handlesTheHomeworkExampleWithExactAmountsAndBudgetRemainder() {
        authenticate();

        String output = run("category add income Зарплата\ncategory add income Подработка\n"
                + "category add expense \"Продукты питания\"\ncategory add expense Развлечения\n"
                + "category add expense Коммунальные\nbudget set \"Продукты питания\" 4000\n"
                + "income 60000 Зарплата\nincome 3000 Подработка\nexpense 800,00 \"Продукты питания\"\n"
                + "expense 3000 Развлечения\nexpense 4500 Коммунальные\nreport\nexit\n");

        assertTrue(output.contains("Доходы: 63000.00"));
        assertTrue(output.contains("Расходы: 8300.00"));
        assertTrue(output.contains("Общий баланс кошелька за всю историю: 54700.00"));
        assertTrue(output.contains("3200.00"));
        assertEquals(5, service.wallet().getEntries().size());
    }

    @Test
    void appliesMultipleCategoriesAndInclusiveDateBounds() {
        authenticate();
        service.createCategory(OperationType.INCOME, "Основная работа");
        service.createCategory(OperationType.INCOME, "Подработка");
        service.createCategory(OperationType.INCOME, "Другое");
        service.add(OperationType.INCOME, new BigDecimal("10"), "Основная работа",
                LocalDate.of(2026, 11, 1), "first");
        service.add(OperationType.INCOME, new BigDecimal("20"), "Основная работа",
                LocalDate.of(2026, 11, 30), "last");
        service.add(OperationType.INCOME, new BigDecimal("30"), "Подработка",
                LocalDate.of(2026, 11, 15), "middle");
        service.add(OperationType.INCOME, new BigDecimal("40"), "Другое",
                LocalDate.of(2026, 11, 15), "unselected");

        String output = run("report --categories \"Основная работа\" Подработка"
                + " --from 2026-11-01 --to 2026-11-30\nexit\n");

        assertTrue(output.contains("Операций: 3"));
        assertTrue(output.contains("Доходы: 60.00"));
        assertTrue(output.contains("Общий баланс кошелька за всю историю: 100.00"));
        assertFalse(output.contains("Другое"));
    }

    @Test
    void storesExplicitDateAndQuotedDescription() {
        authenticate();
        service.createCategory(OperationType.INCOME, "Salary");

        run("income 120,50 Salary --note \"За первую половину месяца\" --date 2026-11-15\nhistory\nexit\n");
        Entry entry = service.wallet().getEntries().get(0);

        assertEquals(new BigDecimal("120.50"), entry.getAmount());
        assertEquals(LocalDate.of(2026, 11, 15), entry.getDate());
        assertEquals("За первую половину месяца", entry.getDescription());
    }

    @Test
    void acceptsInlineFlagsForNamesAndNotesBeginningWithDashes() {
        authenticate();

        String output = run("category add expense --food\nexpense 10 --food --note=--text --date=2026-11-15\n"
                + "report --categories=--food --from=2026-11-15 --to=2026-11-15\nexit\n");

        assertFalse(output.contains("Ошибка:"));
        assertTrue(output.contains("Расходы: 10.00"));
        assertEquals("--text", service.wallet().getEntries().get(0).getDescription());
        assertEquals(LocalDate.of(2026, 11, 15), service.wallet().getEntries().get(0).getDate());
    }

    @Test
    void acceptsInlineCategoryFollowedByOrdinaryCategories() {
        authenticate();
        service.createCategory(OperationType.INCOME, "--salary");
        service.createCategory(OperationType.INCOME, "Extra income");
        service.add(OperationType.INCOME, new BigDecimal("10"), "--salary", null, null);
        service.add(OperationType.INCOME, new BigDecimal("20"), "Extra income", null, null);

        String output = run("report --categories=--salary \"Extra income\"\nexit\n");

        assertTrue(output.contains("Доходы: 30.00"));
        assertTrue(output.contains("Операций: 2"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "income 100 Salary --date 2026-11-01 --date 2026-11-02",
            "income 100 Salary --note one --note two", "income 100 Salary --unknown value",
            "income 100 Salary --date", "income 100 Salary --date 2026-02-30",
            "income 100 Salary --date 1899-12-31", "income 100 Salary --date 2026-1-01",
            "report --from 2026-11-01 --from 2026-11-02", "report --categories",
            "report --categories Salary --categories Salary", "report --unknown value", "report extra",
            "report --categories=Salary --categories Salary", "report --from=2026-11-01 --from 2026-11-02",
            "report --unknown=value", "report --categories=", "income 100 Salary --note=one --note two",
            "history --to 2026-11-20 --to 2026-11-21", "transfer bob 10 --note one --note two",
            "transfer bob 10 --date 2026-11-01", "export-csv", "category add other Name", "budget set Food",
            "income 0 Salary", "income 1.001 Salary", "income 1e3 Salary", "expense -1 Food"
    })
    void rejectsMalformedParametersWithoutAddingOperations(String command) {
        authenticate();
        service.createCategory(OperationType.INCOME, "Salary");
        service.createCategory(OperationType.EXPENSE, "Food");

        String output = run(command + "\nuser\nexit\n");

        assertTrue(output.contains("Ошибка:"));
        assertTrue(output.contains("Текущий пользователь: alice"));
        assertTrue(service.wallet().getEntries().isEmpty());
    }

    @Test
    void explainsUnterminatedQuotesAndUnknownCommandsThenContinues() {
        String output = run("category add income \"broken\nunknown\n\nhelp\nexit\n");

        assertTrue(output.contains("Незакрытая кавычка"));
        assertTrue(output.contains("Неизвестная команда"));
        assertTrue(output.contains("Введите команду. Справка: help."));
        assertTrue(output.contains("export-json"));
    }

    @Test
    void renamesCategoriesAndDeletesAnUnusedCategoryAfterRemovingItsBudget() {
        authenticate();

        String output = run("category add expense \"Старая категория\"\n"
                + "category rename \"Старая категория\" \"Новая категория\"\n"
                + "budget set \"Новая категория\" 0\ncategory delete \"Новая категория\"\n"
                + "budget remove \"Новая категория\"\ncategory delete \"Новая категория\"\ncategories\nexit\n");

        assertTrue(output.contains("Категория переименована."));
        assertTrue(output.contains("Ошибка:"));
        assertTrue(output.contains("Категория удалена."));
        assertTrue(service.wallet().getCategories().isEmpty());
    }

    @Test
    void printsBudgetAlertsAfterCommandsAndDrainsThem() {
        authenticate();
        service.createCategory(OperationType.EXPENSE, "Food");
        service.setBudget("Food", new BigDecimal("100"));

        String output = run("expense 80 Food\nexpense 20 Food\nexpense 1 Food\nnotifications\nexit\n");

        assertTrue(output.contains("Уведомление:"));
        assertTrue(output.contains("80%"));
        assertTrue(output.contains("бюджет исчерпан"));
        assertTrue(output.contains("Новых уведомлений нет."));
        assertTrue(service.takeNotifications().isEmpty());
    }

    @Test
    void switchesAccountsWithoutExposingAnotherWallet() {
        authenticate();
        service.createCategory(OperationType.INCOME, "SecretIncome");
        service.add(OperationType.INCOME, new BigDecimal("100"), "SecretIncome", null, null);
        service.logout();
        service.register("bob", "bob-pass".toCharArray());

        String output = run("login bob\nbob-pass\nreport\ncategories\nlogout\nuser\nexit\n");

        assertTrue(output.contains("Доходы: 0.00"));
        assertFalse(output.contains("SecretIncome"));
        assertTrue(output.contains("Вход не выполнен."));
        assertTrue(service.currentLogin().isEmpty());
    }

    @Test
    void preservesTheSessionWhenALoginAttemptIsMadeWhileSignedIn() {
        authenticate();

        String output = run("login bob\nuser\nexit\n");

        assertTrue(output.contains("Сначала выйдите"));
        assertTrue(output.contains("Текущий пользователь: alice"));
        assertFalse(output.contains("Пароль: "));
    }

    @Test
    void transfersFundsAndShowsTheRecipientsQueuedNotificationOnLogin() {
        service.register("alice", "alice-pass".toCharArray());
        service.register("bob", "bob-pass".toCharArray());
        service.login("alice", "alice-pass".toCharArray());
        service.createCategory(OperationType.INCOME, "Salary");
        service.add(OperationType.INCOME, new BigDecimal("100"), "Salary", null, null);

        String output = run("transfer bob 25,00 --note \"За общий обед\"\nreport\nlogout\n"
                + "login bob\nbob-pass\nreport\nhistory\nexit\n");
        Entry received = service.wallet().getEntries().get(0);
        Entry sent = repository.state.getAccounts().get("alice").getWallet().getEntries().get(1);

        assertTrue(output.contains("Перевод выполнен и сохранён у обоих пользователей."));
        assertTrue(output.contains("Общий баланс кошелька за всю историю: 75.00"));
        assertTrue(output.contains("Общий баланс кошелька за всю историю: 25.00"));
        assertTrue(output.contains("Получен перевод"));
        assertEquals(sent.getTransferId(), received.getTransferId());
        assertEquals("alice", received.getCounterparty());
        assertEquals("За общий обед", received.getDescription());
    }

    @Test
    void exportsImportsAndWritesFilteredReportsToQuotedPaths() throws Exception {
        authenticate();
        service.createCategory(OperationType.INCOME, "Salary");
        service.add(OperationType.INCOME, new BigDecimal("100"), "Salary", null, null);
        Path json = temporary.resolve("my wallet.json");
        Path report = temporary.resolve("my report.txt");
        Path csv = temporary.resolve("my entries.csv");

        String output = run("export-json " + quote(json) + "\nincome 50 Salary\nimport-json " + quote(json)
                + "\nreport-file " + quote(report) + " --categories Salary\nexport-csv " + quote(csv)
                + " --from 2026-11-28 --to 2026-11-28\nexit\n");

        assertFalse(output.contains("Ошибка:"));
        assertEquals(1, service.wallet().getEntries().size());
        assertTrue(Files.readString(report).contains("Доходы: 100.00"));
        assertTrue(Files.readString(csv).contains(";INCOME;Salary;100.00;"));
        String snapshot = Files.readString(json);
        assertFalse(snapshot.contains("passwordHash"));
        assertEquals(1, snapshots.decode("alice", snapshot).getEntries().size());
    }

    @Test
    void refusesToOverwriteExistingExports() throws Exception {
        authenticate();
        Path file = temporary.resolve("existing.json");
        Files.writeString(file, "keep existing content", StandardCharsets.UTF_8);

        String output = run("export-json " + quote(file) + "\nreport-file " + quote(file) + "\nexit\n");

        assertTrue(output.contains("Файл уже существует"));
        assertEquals("keep existing content", Files.readString(file));
    }

    @Test
    void invalidImportPreservesTheOriginalWallet() throws Exception {
        authenticate();
        service.createCategory(OperationType.INCOME, "Salary");
        service.add(OperationType.INCOME, new BigDecimal("100"), "Salary", null, null);
        Path file = temporary.resolve("invalid.json");
        Files.writeString(file, "{broken}", StandardCharsets.UTF_8);

        String output = run("import-json " + quote(file) + "\nreport\nexit\n");

        assertTrue(output.contains("Ошибка:"));
        assertTrue(output.contains("Доходы: 100.00"));
        assertEquals(1, service.wallet().getEntries().size());
    }

    @Test
    void refusesAnImportThatWouldDeleteAnExistingTransfer() throws Exception {
        service.register("alice", "alice-pass".toCharArray());
        service.register("bob", "bob-pass".toCharArray());
        service.login("alice", "alice-pass".toCharArray());
        service.createCategory(OperationType.INCOME, "Salary");
        service.add(OperationType.INCOME, new BigDecimal("100"), "Salary", null, null);
        Path old = temporary.resolve("before-transfer.json");
        Files.writeString(old, service.exportSnapshot(), StandardCharsets.UTF_8);
        service.transfer("bob", new BigDecimal("25"), "transfer");

        String output = run("import-json " + quote(old) + "\nreport\nexit\n");

        assertTrue(output.contains("Ошибка:"));
        assertEquals(new BigDecimal("75.00"), service.report(Set.of(), null, null).getBalance());
        assertEquals(2, service.wallet().getEntries().size());
        assertEquals(1, repository.state.getAccounts().get("bob").getWallet().getEntries().size());
    }

    @Test
    void continuesAfterASaveFailureWithoutKeepingTheRejectedMutation() {
        authenticate();
        repository.failNext = true;

        String output = run("category add income Rejected\ncategory add income Accepted\ncategories\nexit\n");

        assertTrue(output.contains("Ошибка:"));
        assertEquals(1, service.wallet().getCategories().size());
        assertEquals("Accepted", service.wallet().getCategories().get(0).getName());
    }

    private void authenticate() {
        service.register("alice", "alice-pass".toCharArray());
        service.login("alice", "alice-pass".toCharArray());
    }

    private String run(String commands) {
        StringWriter captured = new StringWriter();
        new ConsoleApp(service, new StringReader(commands), new PrintWriter(captured)).run();
        return captured.toString();
    }

    private static String quote(Path path) {
        return "\"" + path.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static final class MemoryRepository implements StateRepository {
        private FinanceState state = new FinanceState();
        private int saves;
        private boolean failNext;

        @Override
        public FinanceState load() {
            return state.copy();
        }

        @Override
        public void save(FinanceState updated) {
            if (failNext) {
                failNext = false;
                throw new FinanceException("Тестовая ошибка сохранения.");
            }
            state = updated.copy();
            saves++;
        }

        @Override
        public void close() {
        }
    }

    private static final class TestPasswordHasher implements PasswordHasher {
        @Override
        public String hash(char[] password) {
            return "test:" + Arrays.hashCode(password);
        }

        @Override
        public boolean verify(char[] password, String encoded) {
            return hash(password).equals(encoded);
        }
    }
}
