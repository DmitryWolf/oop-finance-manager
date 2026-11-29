package ru.mephi.finance.cli;

import ru.mephi.finance.core.FinanceException;

import java.util.ArrayList;
import java.util.List;

public final class CommandLineParser {
    private CommandLineParser() {
    }

    public static List<String> parse(String line) {
        List<String> arguments = new ArrayList<>();
        if (line == null) {
            return arguments;
        }
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character == '\\' && index + 1 < line.length()) {
                char next = line.charAt(index + 1);
                boolean escaped = next == '\\' || (quote == 0
                        ? next == '\'' || next == '"' || Character.isWhitespace(next)
                        : next == quote);
                if (escaped) {
                    current.append(next);
                    index++;
                    started = true;
                    continue;
                }
            }
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                } else {
                    current.append(character);
                }
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                started = true;
            } else if (Character.isWhitespace(character)) {
                if (started) {
                    arguments.add(current.toString());
                    current.setLength(0);
                    started = false;
                }
            } else {
                current.append(character);
                started = true;
            }
        }
        if (quote != 0) {
            throw new FinanceException("Незакрытая кавычка. Завершите имя или текст той же кавычкой.");
        }
        if (started) {
            arguments.add(current.toString());
        }
        return List.copyOf(arguments);
    }
}
