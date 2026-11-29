package ru.mephi.finance.infra;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import ru.mephi.finance.core.FinanceException;

public final class TextFiles {
    static final int MAX_BYTES = 16 * 1024 * 1024;

    private TextFiles() {
    }

    public static String read(Path file) {
        requirePath(file);
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new FinanceException("Файл превышает допустимый размер 16 МиБ.");
            }
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IOException | SecurityException exception) {
            throw new FinanceException("Не удалось прочитать UTF-8 файл. Проверьте путь, кодировку и права доступа.");
        }
    }

    public static void writeNew(Path file, String content) {
        requirePath(file);
        byte[] bytes = encode(content);
        boolean created = false;
        try (OutputStream output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            created = true;
            output.write(bytes);
        } catch (FileAlreadyExistsException exception) {
            throw new FinanceException("Файл уже существует. Выберите новое имя: существующие данные не перезаписываются.");
        } catch (IOException | SecurityException exception) {
            if (created) {
                deletePartial(file);
            }
            throw new FinanceException("Не удалось создать файл. Проверьте каталог и права доступа.");
        }
    }

    static byte[] encode(String content) {
        if (content == null || content.length() > MAX_BYTES) {
            throw new FinanceException("Текст отсутствует или превышает допустимый размер 16 МиБ.");
        }
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(content));
            if (encoded.remaining() > MAX_BYTES) {
                throw new FinanceException("Текст превышает допустимый размер 16 МиБ в UTF-8.");
            }
            byte[] result = new byte[encoded.remaining()];
            encoded.get(result);
            return result;
        } catch (CharacterCodingException exception) {
            throw new FinanceException("Текст содержит недопустимые символы Unicode.");
        }
    }

    private static void requirePath(Path file) {
        if (file == null) {
            throw new FinanceException("Укажите путь к файлу.");
        }
    }

    private static void deletePartial(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException | SecurityException exception) {
            return;
        }
    }
}
