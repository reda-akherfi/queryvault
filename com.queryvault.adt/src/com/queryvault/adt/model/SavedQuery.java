package com.queryvault.adt.model;

import java.util.Locale;
import java.util.UUID;

/** One stored, optionally parameterized ABAP SQL query. */
public class SavedQuery {
    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String tags = "";
    public String description = "";
    public String sql = "";
    public int maxRows = 500;

    public SavedQuery copy() {
        SavedQuery q = new SavedQuery();
        q.name = name;
        q.tags = tags;
        q.description = description;
        q.sql = sql;
        q.maxRows = maxRows;
        return q;
    }

    /** True if every whitespace-separated token of the filter occurs in name, tags, description or SQL. */
    public boolean matches(String filter) {
        if (filter == null || filter.isBlank()) return true;
        String hay = (name + " " + tags + " " + description + " " + sql).toLowerCase(Locale.ROOT);
        for (String tok : filter.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (!hay.contains(tok)) return false;
        }
        return true;
    }
}
