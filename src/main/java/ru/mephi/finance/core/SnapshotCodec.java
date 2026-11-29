package ru.mephi.finance.core;

public interface SnapshotCodec {
    String encode(String owner, Wallet wallet);

    Wallet decode(String owner, String json);
}
