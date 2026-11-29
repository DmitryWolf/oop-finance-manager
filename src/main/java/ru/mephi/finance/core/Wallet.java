package ru.mephi.finance.core;

import java.util.ArrayList;
import java.util.List;

public final class Wallet {
    private final List<Category> categories;
    private final List<Entry> entries;

    public Wallet() {
        this(new ArrayList<>(), new ArrayList<>());
    }

    public Wallet(List<Category> categories, List<Entry> entries) {
        this.categories = new ArrayList<>(categories);
        this.entries = new ArrayList<>(entries);
    }

    public List<Category> getCategories() {
        return categories;
    }

    public List<Entry> getEntries() {
        return entries;
    }

    public Wallet copy() {
        List<Category> copiedCategories = new ArrayList<>();
        categories.forEach(category -> copiedCategories.add(category.copy()));
        List<Entry> copiedEntries = new ArrayList<>();
        entries.forEach(entry -> copiedEntries.add(entry.copy()));
        return new Wallet(copiedCategories, copiedEntries);
    }
}
