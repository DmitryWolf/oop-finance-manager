package ru.mephi.finance;

import ru.mephi.finance.cli.ConsoleApp;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.infra.JsonSnapshotCodec;
import ru.mephi.finance.infra.JsonStateRepository;
import ru.mephi.finance.infra.Pbkdf2PasswordHasher;

import java.io.Console;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        PrintWriter output = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        PrintWriter errors = new PrintWriter(new OutputStreamWriter(System.err, StandardCharsets.UTF_8), true);
        int status = run(args, output, errors);
        if (status != 0) {
            System.exit(status);
        }
    }

    private static int run(String[] args, PrintWriter output, PrintWriter errors) {
        if (args.length == 1 && args[0].equals("--help")) {
            output.println("Запуск: java -jar target/finance-manager-1.0.0.jar [--data <путь>]");
            output.println("Хранилище по умолчанию: data/finance.json");
            output.println("После запуска введите help. Пароль вводится отдельно от команды.");
            return 0;
        }
        try {
            Path data;
            if (args.length == 0) {
                data = Path.of("data/finance.json");
            } else if (args.length == 2 && args[0].equals("--data") && !args[1].isBlank()) {
                data = Path.of(args[1]);
            } else {
                throw new FinanceException("Используйте --data <путь> или --help.");
            }
            try (JsonStateRepository repository = new JsonStateRepository(data)) {
                FinanceService service = new FinanceService(repository, new Pbkdf2PasswordHasher(),
                        new JsonSnapshotCodec(), Clock.systemUTC());
                Console console = System.console();
                Reader input = console == null
                        ? new InputStreamReader(System.in, StandardCharsets.UTF_8) : console.reader();
                ConsoleApp.PasswordReader passwords = console == null ? null
                        : prompt -> console.readPassword("%s", prompt);
                if (console == null) {
                    output.println("Защищённая консоль недоступна: пароль читается отдельной строкой стандартного ввода.");
                }
                new ConsoleApp(service, input, output, passwords).run();
            }
            return 0;
        } catch (FinanceException | IllegalArgumentException exception) {
            errors.println("Ошибка: " + exception.getMessage());
            return 1;
        }
    }
}
