package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

final class FinanceTestSupport {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC);
    static final LocalDate TODAY = LocalDate.of(2026, 11, 28);

    private FinanceTestSupport() {
    }

    static BigDecimal money(String value) {
        return new BigDecimal(value).setScale(2);
    }

    static char[] password() {
        return "test-password-123".toCharArray();
    }

    static final class MemoryRepository implements StateRepository {
        private FinanceState state = new FinanceState();
        private int saveCount;
        private boolean failSave;
        private boolean failLoad;

        @Override
        public FinanceState load() {
            if (failLoad) {
                throw new FinanceException("Ошибка чтения тестового хранилища.");
            }
            return state.copy();
        }

        @Override
        public void save(FinanceState value) {
            if (failSave) {
                throw new FinanceException("Ошибка записи тестового хранилища.");
            }
            state = value.copy();
            saveCount++;
        }

        @Override
        public void close() {
        }

        FinanceState stored() {
            return state.copy();
        }

        int saves() {
            return saveCount;
        }

        void failSaving(boolean value) {
            failSave = value;
        }

        void failLoading(boolean value) {
            failLoad = value;
        }
    }

    static final class FakeHasher implements PasswordHasher {
        @Override
        public String hash(char[] value) {
            return "fake:" + Arrays.hashCode(value);
        }

        @Override
        public boolean verify(char[] value, String encoded) {
            return hash(value).equals(encoded);
        }
    }

    static final class MemorySnapshots implements SnapshotCodec {
        private final Map<String, Wallet> wallets = new LinkedHashMap<>();
        private final Map<String, String> owners = new LinkedHashMap<>();

        @Override
        public String encode(String owner, Wallet wallet) {
            String identifier = "snapshot-" + wallets.size();
            wallets.put(identifier, wallet.copy());
            owners.put(identifier, owner);
            return identifier;
        }

        @Override
        public Wallet decode(String owner, String document) {
            if (!owner.equals(owners.get(document))) {
                throw new FinanceException("Снимок отсутствует или принадлежит другому пользователю.");
            }
            return wallets.get(document).copy();
        }
    }
}
