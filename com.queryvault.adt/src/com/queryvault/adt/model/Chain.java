package com.queryvault.adt.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chained queries: a query can use the values of a column returned by an EARLIER query in the same run.
 *
 * <pre>
 *   {{@Task objects.OBJ_NAME}}         'A', 'B', 'C'   distinct values, quoted (for IN ( ... ))
 *   {{@Task objects.OBJ_NAME:first}}   'A'             first value only (for = )
 *   {{@Counts.N:raw}}                  1, 2, 3         unquoted (numbers)
 * </pre>
 *
 * Values come from the referenced query's result on the same system if it ran there, otherwise from every
 * system it ran on (so DEV results can feed a QUA query). Long lists are split into several statements.
 */
public final class Chain {

    /** Above this many values in one reference, the statement is split and the results merged. */
    public static final int CHUNK = 200;

    // name = everything up to the LAST dot, so query names may contain dots
    private static final Pattern REF = Pattern.compile(
            "\\{\\{\\s*@\\s*([^{}]+?)\\s*\\.\\s*([A-Za-z0-9_/]+)\\s*(?::\\s*([A-Za-z ,]+?))?\\s*\\}\\}");

    public static final class Ref {
        public final String query;
        public final String column;
        public final Set<String> mods = new LinkedHashSet<>();
        final String placeholder;

        Ref(String query, String column, String mods, String placeholder) {
            this.query = query.trim();
            this.column = column.trim();
            this.placeholder = placeholder;
            if (mods != null) {
                for (String m : mods.split("[,\\s]+")) {
                    if (!m.isBlank()) this.mods.add(m.trim().toLowerCase(Locale.ROOT));
                }
            }
        }

        public String key() { return norm(query) + "." + column.toUpperCase(Locale.ROOT); }

        boolean single() { return mods.contains("first"); }
    }

    private Chain() {}

    /** Normalised query name used for matching references (case and spacing do not matter). */
    public static String norm(String name) {
        return name == null ? "" : name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static List<Ref> refs(String sql) {
        List<Ref> out = new ArrayList<>();
        if (sql == null) return out;
        Matcher m = REF.matcher(sql);
        while (m.find()) out.add(new Ref(m.group(1), m.group(2), m.group(3), m.group()));
        return out;
    }

    public static boolean hasRefs(String sql) { return !refs(sql).isEmpty(); }

    /**
     * Expands every reference. {@code values} maps {@link Ref#key()} to the distinct values (in result order).
     * Returns one statement, or several if one reference has more than {@link #CHUNK} values.
     * Throws IllegalStateException with a readable reason if a reference has no values.
     */
    public static List<String> expand(String sql, Map<String, List<String>> values) {
        List<Ref> refs = refs(sql);
        Ref biggest = null;
        for (Ref r : refs) {
            List<String> v = values.get(r.key());
            if (v == null || v.isEmpty()) {
                throw new IllegalStateException("Skipped: \"" + r.query + "\" returned no values for " + r.column);
            }
            if (!r.single() && v.size() > CHUNK && (biggest == null || v.size() > values.get(biggest.key()).size())) {
                biggest = r;
            }
        }
        List<String> out = new ArrayList<>();
        if (biggest == null) {
            out.add(substitute(sql, refs, values, null, null));
            return out;
        }
        List<String> all = values.get(biggest.key());
        for (int i = 0; i < all.size(); i += CHUNK) {
            out.add(substitute(sql, refs, values, biggest, all.subList(i, Math.min(all.size(), i + CHUNK))));
        }
        return out;
    }

    private static String substitute(String sql, List<Ref> refs, Map<String, List<String>> values, Ref chunked,
            List<String> chunk) {
        String s = sql;
        for (Ref r : refs) {
            List<String> v = r == chunked ? chunk : values.get(r.key());
            s = s.replace(r.placeholder, render(v, r));
        }
        return s;
    }

    private static String render(List<String> values, Ref r) {
        boolean raw = r.mods.contains("raw");
        List<String> items = r.single() ? values.subList(0, 1) : values;
        StringBuilder sb = new StringBuilder();
        for (String v : items) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(raw ? v.trim() : "'" + v.replace("'", "''") + "'");
        }
        return sb.toString();
    }

    /** Distinct, non-empty values of one column, in row order. */
    public static List<String> distinct(List<String> columns, List<String[]> rows, String column) {
        int idx = -1;
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).equalsIgnoreCase(column)) idx = i;
        }
        if (idx < 0) return null;
        Set<String> seen = new LinkedHashSet<>();
        for (String[] row : rows) {
            if (idx < row.length && row[idx] != null && !row[idx].isEmpty()) seen.add(row[idx]);
        }
        return new ArrayList<>(seen);
    }
}
