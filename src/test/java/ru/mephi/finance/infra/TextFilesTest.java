package ru.mephi.finance.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.mephi.finance.core.FinanceException;

class TextFilesTest {
    @TempDir
    Path directory;

    @Test
    void preservesUtf8AndLineBreaksExactly() {
        Path file = directory.resolve("отчёт с пробелами.txt");
        String text = "Продукты: 800.25 ₽\nСледующая строка\n";

        TextFiles.writeNew(file, text);

        assertEquals(text, TextFiles.read(file));
    }

    @Test
    void neverOverwritesAnExistingFile() throws IOException {
        Path file = directory.resolve("finance.json");
        Files.writeString(file, "existing state");

        FinanceException exception = assertThrows(FinanceException.class,
                () -> TextFiles.writeNew(file, "new export"));

        assertTrue(exception.getMessage().contains("уже существует"));
        assertEquals("existing state", Files.readString(file));
    }

    @Test
    void missingInputAndMissingOutputDirectoryProduceFriendlyErrors() {
        assertThrows(FinanceException.class, () -> TextFiles.read(directory.resolve("missing.json")));
        assertThrows(FinanceException.class, () -> TextFiles.writeNew(directory.resolve("missing/export.json"), "{}"));
    }

    @Test
    void directoriesCannotBeReadOrOverwrittenAsTextFiles() {
        assertThrows(FinanceException.class, () -> TextFiles.read(directory));
        assertThrows(FinanceException.class, () -> TextFiles.writeNew(directory, "{}"));
        assertTrue(Files.isDirectory(directory));
    }

    @Test
    void rejectsMalformedUtf8InsteadOfReplacingCharacters() throws IOException {
        Path file = directory.resolve("invalid.json");
        Files.write(file, new byte[]{(byte) 0xc3, 0x28});

        assertThrows(FinanceException.class, () -> TextFiles.read(file));
    }

    @Test
    void rejectsInvalidUnicodeBeforeCreatingTheOutputFile() {
        Path file = directory.resolve("invalid.txt");

        assertThrows(FinanceException.class, () -> TextFiles.writeNew(file, "unpaired \uD800"));
        assertFalse(Files.exists(file));
    }

    @Test
    void rejectsFilesAboveTheReadLimit() throws IOException {
        Path file = directory.resolve("large.json");
        try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(file,
                java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
            channel.position(TextFiles.MAX_BYTES);
            channel.write(java.nio.ByteBuffer.wrap(new byte[]{0}));
        }

        assertThrows(FinanceException.class, () -> TextFiles.read(file));
    }

    @Test
    void rejectsNullPathsAndMissingOutputText() {
        assertThrows(FinanceException.class, () -> TextFiles.read(null));
        assertThrows(FinanceException.class, () -> TextFiles.writeNew(null, "text"));
        assertThrows(FinanceException.class, () -> TextFiles.writeNew(directory.resolve("file.txt"), null));
    }
}
