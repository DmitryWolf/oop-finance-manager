package ru.mephi.finance.infra;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.FinanceState;
import ru.mephi.finance.core.StateRepository;
import ru.mephi.finance.core.StateValidator;

public final class JsonStateRepository implements StateRepository {
    private final Path file;
    private FileChannel lockChannel;
    private FileLock lock;
    private boolean closed;

    public JsonStateRepository(Path file) {
        if (file == null || file.toAbsolutePath().normalize().getFileName() == null) {
            throw new FinanceException("Укажите путь к файлу кошельков.");
        }
        this.file = file.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.file.getParent());
            Path lockFile = this.file.resolveSibling(this.file.getFileName() + ".lock");
            lockChannel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = lockChannel.tryLock();
            if (lock == null) {
                closeChannel();
                throw new FinanceException("Файл кошельков используется другим экземпляром программы.");
            }
        } catch (OverlappingFileLockException exception) {
            closeChannel();
            throw new FinanceException("Файл кошельков используется другим экземпляром программы.");
        } catch (IOException | SecurityException exception) {
            closeChannel();
            throw new FinanceException("Не удалось открыть хранилище или создать блокировку.");
        }
    }

    @Override
    public synchronized FinanceState load() {
        requireOpen();
        if (Files.notExists(file)) {
            return new FinanceState();
        }
        try {
            FinanceState state = JsonDocuments.decodeState(JsonDocuments.parse(TextFiles.read(file)));
            StateValidator.validate(state);
            return state;
        } catch (RuntimeException exception) {
            throw new FinanceException("Файл кошельков повреждён, недоступен или имеет неверный формат. Данные не изменены.");
        }
    }

    @Override
    public synchronized void save(FinanceState state) {
        requireOpen();
        byte[] bytes;
        try {
            StateValidator.validate(state);
            bytes = TextFiles.encode(JsonDocuments.print(JsonDocuments.encodeState(state)));
        } catch (RuntimeException exception) {
            throw new FinanceException("Некорректное состояние или превышен размер хранилища. Предыдущие данные сохранены.");
        }
        Path temporary = null;
        try {
            temporary = Files.createTempFile(file.getParent(), "finance-", ".tmp");
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | SecurityException exception) {
            throw new FinanceException("Не удалось атомарно сохранить кошельки. Предыдущий файл не заменён.");
        } finally {
            removeTemporary(temporary);
        }
    }

    private static void removeTemporary(Path temporary) {
        if (temporary != null) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException | SecurityException exception) {
                return;
            }
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new FinanceException("Хранилище уже закрыто.");
        }
    }

    private void closeChannel() {
        if (lockChannel != null) {
            try {
                lockChannel.close();
            } catch (IOException exception) {
                return;
            }
        }
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                lock.release();
                lockChannel.close();
            } catch (IOException exception) {
                closeChannel();
                throw new FinanceException("Не удалось корректно закрыть хранилище.");
            }
        }
    }
}
