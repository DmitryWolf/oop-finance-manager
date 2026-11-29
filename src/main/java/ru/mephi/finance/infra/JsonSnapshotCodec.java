package ru.mephi.finance.infra;

import com.google.gson.JsonObject;
import ru.mephi.finance.core.FinanceException;
import ru.mephi.finance.core.Rules;
import ru.mephi.finance.core.SnapshotCodec;
import ru.mephi.finance.core.StateValidator;
import ru.mephi.finance.core.Wallet;

public final class JsonSnapshotCodec implements SnapshotCodec {
    @Override
    public String encode(String owner, Wallet wallet) {
        try {
            String login = Rules.login(owner);
            StateValidator.validateWallet(wallet);
            JsonObject document = new JsonObject();
            document.addProperty("schemaVersion", 1);
            document.addProperty("owner", login);
            document.add("wallet", JsonDocuments.encodeWallet(wallet));
            return JsonDocuments.print(document);
        } catch (RuntimeException exception) {
            throw new FinanceException("Не удалось сформировать снимок кошелька: проверьте данные и размер.");
        }
    }

    @Override
    public Wallet decode(String owner, String json) {
        try {
            JsonObject document = JsonDocuments.object(JsonDocuments.parse(json), "schemaVersion", "owner", "wallet");
            JsonDocuments.requireVersion(document);
            if (!JsonDocuments.text(document.get("owner")).equals(Rules.login(owner))) {
                throw new FinanceException("Снимок принадлежит другому пользователю. Импорт отменён.");
            }
            Wallet wallet = JsonDocuments.decodeWallet(document.get("wallet"));
            StateValidator.validateWallet(wallet);
            return wallet;
        } catch (FinanceException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new FinanceException("Неверный JSON-снимок: проверьте формат, версию, поля и размер.");
        }
    }
}
