package ru.mephi.finance.cli;

import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.core.OperationType;
import ru.mephi.finance.core.Rules;
import ru.mephi.finance.infra.TextFiles;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class ConsoleApp {
    private final FinanceService service;
    private final BufferedReader input;
    private final PrintWriter output;
    private final PasswordReader passwords;

    public ConsoleApp(FinanceService service, Reader input, PrintWriter output) {
        this(service, input, output, null);
    }

    public ConsoleApp(FinanceService service, Reader input, PrintWriter output, PasswordReader passwords) {
        this.service = Objects.requireNonNull(service);
        this.input = new BufferedReader(Objects.requireNonNull(input));
        this.output = Objects.requireNonNull(output);
        this.passwords = passwords;
    }

    public void run() {
        output.println("Личные финансы");
        output.println("Введите help для справки. Начните с register <логин> или login <логин>.");
        boolean running = true;
        while (running) {
            output.print(service.currentLogin().orElse("гость") + "> ");
            output.flush();
            try {
                String line = input.readLine();
                if (line == null) {
                    output.println();
                    break;
                }
                List<String> arguments = CommandLineParser.parse(line);
                if (arguments.isEmpty()) {
                    output.println("Введите команду. Справка: help.");
                    continue;
                }
                running = execute(arguments);
                showNotifications(false);
            } catch (EndOfInputException exception) {
                output.println();
                break;
            } catch (FinanceException exception) {
                output.println("Ошибка: " + exception.getMessage());
            } catch (IOException exception) {
                throw new FinanceException("Не удалось прочитать ввод.", exception);
            }
        }
        service.save();
        output.println("Данные сохранены. Работа завершена.");
        output.flush();
    }

    private boolean execute(List<String> arguments) throws IOException {
        String command = arguments.get(0).toLowerCase(Locale.ROOT);
        switch (command) {
            case "register":
                register(arguments);
                break;
            case "login":
                login(arguments);
                break;
            case "logout":
                requireCount(arguments, 1, "logout");
                service.logout();
                output.println("Вы вышли из аккаунта. Данные сохранены.");
                break;
            case "user":
                requireCount(arguments, 1, "user");
                showUser();
                break;
            case "category":
                category(arguments);
                break;
            case "categories":
                requireCount(arguments, 1, "categories");
                output.print(ReportFormatter.categories(service.wallet()));
                break;
            case "budget":
                budget(arguments);
                break;
            case "income":
            case "expense":
                add(arguments, command.equals("income") ? OperationType.INCOME : OperationType.EXPENSE);
                break;
            case "transfer":
                transfer(arguments);
                break;
            case "report":
                report(arguments, 1, null);
                break;
            case "report-file":
                requireMinimum(arguments, 2, "report-file <путь> [фильтры]");
                report(arguments, 2, path(arguments.get(1)));
                break;
            case "history":
                Filters history = parseFilters(arguments, 1);
                output.print(ReportFormatter.history(service.wallet(),
                        service.history(history.categories, history.from, history.to)));
                break;
            case "export-json":
                requireCount(arguments, 2, "export-json <путь>");
                TextFiles.writeNew(path(arguments.get(1)), service.exportSnapshot());
                output.println("Кошелёк экспортирован в JSON.");
                break;
            case "import-json":
                requireCount(arguments, 2, "import-json <путь>");
                service.importSnapshot(TextFiles.read(path(arguments.get(1))));
                output.println("Кошелёк заменён данными из JSON и сохранён.");
                break;
            case "export-csv":
                requireMinimum(arguments, 2, "export-csv <путь> [фильтры]");
                Filters csv = parseFilters(arguments, 2);
                String document = ReportFormatter.csv(service.wallet(),
                        service.history(csv.categories, csv.from, csv.to));
                TextFiles.writeNew(path(arguments.get(1)), document);
                output.println("Выбранные операции экспортированы в CSV.");
                break;
            case "notifications":
                requireCount(arguments, 1, "notifications");
                showNotifications(true);
                break;
            case "help":
                requireCount(arguments, 1, "help");
                showHelp();
                break;
            case "exit":
                requireCount(arguments, 1, "exit");
                return false;
            default:
                throw new FinanceException("Неизвестная команда. Введите help для справки.");
        }
        return true;
    }

    private void register(List<String> arguments) throws IOException {
        requireCount(arguments, 2, "register <логин>");
        requireGuest();
        char[] password = null;
        char[] repeated = null;
        try {
            password = readPassword("Пароль: ");
            repeated = readPassword("Повторите пароль: ");
            if (!Arrays.equals(password, repeated)) {
                throw new FinanceException("Пароли не совпадают.");
            }
            service.register(arguments.get(1), password);
            output.println("Пользователь зарегистрирован. Для входа выполните login <логин>.");
        } finally {
            clear(password);
            clear(repeated);
        }
    }

    private void login(List<String> arguments) throws IOException {
        requireCount(arguments, 2, "login <логин>");
        requireGuest();
        char[] password = null;
        try {
            password = readPassword("Пароль: ");
            service.login(arguments.get(1), password);
            showUser();
        } finally {
            clear(password);
        }
    }

    private void requireGuest() {
        if (service.currentLogin().isPresent()) {
            throw new FinanceException("Сначала выйдите из текущего аккаунта командой logout.");
        }
    }

    private char[] readPassword(String prompt) throws IOException {
        char[] result;
        if (passwords != null) {
            result = passwords.readPassword(prompt);
        } else {
            output.print(prompt);
            output.flush();
            String line = input.readLine();
            result = line == null ? null : line.toCharArray();
        }
        if (result == null) {
            throw new EndOfInputException();
        }
        return result;
    }

    private static void clear(char[] password) {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    private void category(List<String> arguments) {
        requireMinimum(arguments, 2, "category add|rename|delete ...");
        switch (arguments.get(1).toLowerCase(Locale.ROOT)) {
            case "add":
                requireCount(arguments, 4, "category add income|expense <имя>");
                service.createCategory(operationType(arguments.get(2)), arguments.get(3));
                output.println("Категория создана.");
                break;
            case "rename":
                requireCount(arguments, 4, "category rename <старое имя> <новое имя>");
                service.renameCategory(arguments.get(2), arguments.get(3));
                output.println("Категория переименована. Операции сохранены.");
                break;
            case "delete":
                requireCount(arguments, 3, "category delete <имя>");
                service.deleteCategory(arguments.get(2));
                output.println("Категория удалена.");
                break;
            default:
                throw new FinanceException("Подкоманды category: add, rename, delete.");
        }
    }

    private void budget(List<String> arguments) {
        requireMinimum(arguments, 2, "budget set|remove ...");
        switch (arguments.get(1).toLowerCase(Locale.ROOT)) {
            case "set":
                requireCount(arguments, 4, "budget set <категория> <сумма>");
                service.setBudget(arguments.get(2), Rules.budget(arguments.get(3)));
                output.println("Бюджет категории сохранён.");
                break;
            case "remove":
                requireCount(arguments, 3, "budget remove <категория>");
                service.removeBudget(arguments.get(2));
                output.println("Бюджет категории удалён.");
                break;
            default:
                throw new FinanceException("Подкоманды budget: set, remove.");
        }
    }

    private void add(List<String> arguments, OperationType type) {
        requireMinimum(arguments, 3, "income|expense <сумма> <категория> [--date дата] [--note текст]");
        LocalDate date = null;
        String note = "";
        Set<String> seen = new LinkedHashSet<>();
        for (int index = 3; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            String flag = optionName(argument);
            if (!flag.equals("--date") && !flag.equals("--note")) {
                throw new FinanceException("Неизвестный параметр операции: " + flag);
            }
            requireUnique(seen, flag);
            String value = argument.contains("=") ? inlineValue(argument) : optionValue(arguments, ++index, flag);
            if (flag.equals("--date")) {
                date = date(value);
            } else {
                note = value;
            }
        }
        service.add(type, Rules.amount(arguments.get(1)), arguments.get(2), date, note);
        output.println(type == OperationType.INCOME ? "Доход добавлен." : "Расход добавлен.");
    }

    private void transfer(List<String> arguments) {
        requireMinimum(arguments, 3, "transfer <логин> <сумма> [--note текст]");
        String note = "";
        Set<String> seen = new LinkedHashSet<>();
        for (int index = 3; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            String flag = optionName(argument);
            if (!flag.equals("--note")) {
                throw new FinanceException("Неизвестный параметр перевода: " + flag);
            }
            requireUnique(seen, flag);
            note = argument.contains("=") ? inlineValue(argument) : optionValue(arguments, ++index, flag);
        }
        service.transfer(arguments.get(1), Rules.amount(arguments.get(2)), note);
        output.println("Перевод выполнен и сохранён у обоих пользователей.");
    }

    private void report(List<String> arguments, int start, Path file) {
        Filters filters = parseFilters(arguments, start);
        String document = ReportFormatter.report(service.report(filters.categories, filters.from, filters.to));
        if (file == null) {
            output.print(document);
        } else {
            TextFiles.writeNew(file, document);
            output.println("Отчёт сохранён в текстовый файл.");
        }
    }

    private static Filters parseFilters(List<String> arguments, int start) {
        Filters result = new Filters();
        Set<String> seen = new LinkedHashSet<>();
        for (int index = start; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            String flag = optionName(argument);
            requireUnique(seen, flag);
            switch (flag) {
                case "--categories":
                    int first = index + 1;
                    boolean inline = argument.contains("=");
                    if (inline) {
                        String category = inlineValue(argument);
                        if (category.isBlank()) {
                            throw new FinanceException("После --categories= укажите категорию.");
                        }
                        result.categories.add(category);
                    }
                    while (index + 1 < arguments.size() && !arguments.get(index + 1).startsWith("--")) {
                        result.categories.add(arguments.get(++index));
                    }
                    if (!inline && index < first) {
                        throw new FinanceException("После --categories укажите хотя бы одну категорию.");
                    }
                    break;
                case "--from":
                    result.from = date(argument.contains("=")
                            ? inlineValue(argument) : optionValue(arguments, ++index, flag));
                    break;
                case "--to":
                    result.to = date(argument.contains("=")
                            ? inlineValue(argument) : optionValue(arguments, ++index, flag));
                    break;
                default:
                    throw new FinanceException("Неизвестный параметр фильтра: " + flag);
            }
        }
        return result;
    }

    private static void requireUnique(Set<String> seen, String flag) {
        if (!seen.add(flag)) {
            throw new FinanceException("Параметр " + flag + " указан повторно.");
        }
    }

    private static String optionName(String argument) {
        int separator = argument.indexOf('=');
        return separator < 0 ? argument : argument.substring(0, separator);
    }

    private static String inlineValue(String argument) {
        return argument.substring(argument.indexOf('=') + 1);
    }

    private static String optionValue(List<String> arguments, int index, String flag) {
        if (index >= arguments.size() || arguments.get(index).startsWith("--")) {
            throw new FinanceException("Не указано значение параметра " + flag + ".");
        }
        return arguments.get(index);
    }

    private static LocalDate date(String value) {
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new DateTimeParseException("format", value, 0);
            }
            LocalDate result = LocalDate.parse(value);
            if (result.getYear() < 1900) {
                throw new DateTimeParseException("range", value, 0);
            }
            return result;
        } catch (DateTimeParseException exception) {
            throw new FinanceException("Дата должна существовать и иметь формат YYYY-MM-DD, год от 1900 до 9999.");
        }
    }

    private static OperationType operationType(String value) {
        switch (value.toLowerCase(Locale.ROOT)) {
            case "income":
                return OperationType.INCOME;
            case "expense":
                return OperationType.EXPENSE;
            default:
                throw new FinanceException("Тип категории: income или expense.");
        }
    }

    private static Path path(String value) {
        try {
            if (value.isBlank()) {
                throw new InvalidPathException(value, "empty");
            }
            return Path.of(value);
        } catch (InvalidPathException exception) {
            throw new FinanceException("Укажите корректный непустой путь к файлу.");
        }
    }

    private static void requireCount(List<String> arguments, int count, String usage) {
        if (arguments.size() != count) {
            throw new FinanceException("Формат команды: " + usage);
        }
    }

    private static void requireMinimum(List<String> arguments, int minimum, String usage) {
        if (arguments.size() < minimum) {
            throw new FinanceException("Формат команды: " + usage);
        }
    }

    private void showUser() {
        output.println(service.currentLogin().map(login -> "Текущий пользователь: " + login)
                .orElse("Вход не выполнен."));
    }

    private void showNotifications(boolean explicit) {
        List<String> notifications = service.takeNotifications();
        if (notifications.isEmpty() && explicit) {
            output.println("Новых уведомлений нет.");
        }
        for (String message : notifications) {
            output.println("Уведомление: " + message);
        }
    }

    private void showHelp() {
        output.println("register <логин>                         регистрация, пароль запрашивается дважды");
        output.println("login <логин>                            вход, пароль запрашивается отдельно");
        output.println("logout | user                            выход из аккаунта или текущий логин");
        output.println("category add income|expense <имя>        создать категорию");
        output.println("category rename <старое> <новое>          переименовать категорию");
        output.println("category delete <имя>                    удалить неиспользуемую категорию");
        output.println("categories                               показать категории и бюджеты");
        output.println("budget set <категория> <сумма>            задать бюджет расходов");
        output.println("budget remove <категория>                убрать бюджет");
        output.println("income <сумма> <категория> [--date дата] [--note текст]");
        output.println("expense <сумма> <категория> [--date дата] [--note текст]");
        output.println("transfer <логин> <сумма> [--note текст]    перевести деньги пользователю");
        output.println("report [фильтры] | history [фильтры]      отчёт или список операций");
        output.println("report-file <путь> [фильтры]              отчёт в новый текстовый файл");
        output.println("export-json <путь> | import-json <путь>   экспорт или замена своего кошелька");
        output.println("export-csv <путь> [фильтры]               операции в новый CSV-файл");
        output.println("notifications | help | exit              уведомления, справка, сохранение и выход");
        output.println("Фильтры: --categories <имя> ... --from YYYY-MM-DD --to YYYY-MM-DD");
        output.println("Имена и пути с пробелами заключайте в одинарные или двойные кавычки.");
        output.println("Значения, начинающиеся с --, задавайте через =: --categories=--food --note=--text");
        output.println("Пример: category add expense \"Продукты питания\"");
        output.println("Пример: expense 800,00 \"Продукты питания\" --note \"Покупки на неделю\"");
        output.println("Бюджеты и общий баланс относятся ко всей истории, фильтры меняют только выборку.");
    }

    @FunctionalInterface
    public interface PasswordReader {
        char[] readPassword(String prompt) throws IOException;
    }

    private static final class Filters {
        private final Set<String> categories = new LinkedHashSet<>();
        private LocalDate from;
        private LocalDate to;
    }

    private static final class EndOfInputException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
