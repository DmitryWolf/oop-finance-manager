package ru.mephi.finance.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mephi.finance.core.FinanceException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandLineParserTest {
    @Test
    void readsQuotedNamesNotesAndWhitespace() {
        assertEquals(List.of("expense", "800,00", "Продукты питания", "--note", "Покупки на неделю"),
                CommandLineParser.parse("  expense\t800,00 \"Продукты питания\" --note 'Покупки на неделю'  "));
    }

    @Test
    void preservesOppositeQuotesAndEscapedQuotes() {
        assertEquals(List.of("one 'two'", "three \"four\"", "say \"hello\""),
                CommandLineParser.parse("\"one 'two'\" 'three \"four\"' \"say \\\"hello\\\"\""));
    }

    @Test
    void preservesWindowsPathSeparators() {
        assertEquals(List.of("export-json", "C:\\Reports\\my wallet.json"),
                CommandLineParser.parse("export-json \"C:\\Reports\\my wallet.json\""));
    }

    @Test
    void allowsEscapedSpacesAndLiteralBackslashes() {
        assertEquals(List.of("my file", "a\\b", "ending\\"),
                CommandLineParser.parse("my\\ file a\\\\b ending\\"));
    }

    @Test
    void preservesAnExplicitEmptyArgument() {
        assertEquals(List.of("category", "add", "income", ""),
                CommandLineParser.parse("category add income \"\""));
    }

    @Test
    void joinsAdjacentQuotedAndUnquotedText() {
        assertEquals(List.of("prefix and suffix"), CommandLineParser.parse("prefix\" and \"suffix"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"unfinished", "'unfinished", "create \"some name"})
    void rejectsUnterminatedQuotes(String input) {
        assertThrows(FinanceException.class, () -> CommandLineParser.parse(input));
    }

    @Test
    void acceptsBlankInput() {
        assertTrue(CommandLineParser.parse("  \t  ").isEmpty());
        assertTrue(CommandLineParser.parse(null).isEmpty());
    }
}
