package com.queryvault.adt.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Placeholder syntax inside SQL:
 *
 * <pre>
 *   {{name}}                 plain value, single quotes are doubled
 *   {{name|default}}         with a default value
 *   {{name:upper}}           upper-cased
 *   {{name:list}}            "A, B C" becomes 'A', 'B', 'C'   (use inside IN ( ... ))
 *   {{name:list,upper|X}}    modifiers combine
 *   {{name:raw}}             inserted exactly as typed
 * </pre>
 */
public final class Params {

    private static final Pattern P = Pattern.compile(
            "\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*(?::\\s*([A-Za-z ,]*?))?\\s*(?:\\|([^}]*))?\\}\\}");

    public static final class Param {
        public final String name;
        public String defaultValue = "";
        public final Set<String> mods = new LinkedHashSet<>();

        Param(String name) { this.name = name; }

        public boolean isList() { return mods.contains("list"); }

        public String hint() {
            List<String> h = new ArrayList<>();
            if (isList()) h.add("comma or space separated list");
            if (mods.contains("upper")) h.add("upper-cased");
            if (mods.contains("raw")) h.add("inserted as typed");
            return String.join(", ", h);
        }
    }

    private Params() {}

    /** Parameters in order of first appearance; modifiers/defaults of later occurrences are merged in. */
    public static LinkedHashMap<String, Param> find(String sql) {
        LinkedHashMap<String, Param> out = new LinkedHashMap<>();
        if (sql == null) return out;
        Matcher m = P.matcher(sql);
        while (m.find()) {
            Param p = out.computeIfAbsent(m.group(1), Param::new);
            if (m.group(2) != null) {
                for (String mod : m.group(2).split("[,\\s]+")) {
                    if (!mod.isBlank()) p.mods.add(mod.trim().toLowerCase(Locale.ROOT));
                }
            }
            if (m.group(3) != null && p.defaultValue.isEmpty()) p.defaultValue = m.group(3).trim();
        }
        return out;
    }

    public static LinkedHashMap<String, Param> findAll(Collection<SavedQuery> queries) {
        LinkedHashMap<String, Param> all = new LinkedHashMap<>();
        for (SavedQuery q : queries) {
            for (Param p : find(q.sql).values()) {
                Param existing = all.get(p.name);
                if (existing == null) all.put(p.name, p);
                else {
                    existing.mods.addAll(p.mods);
                    if (existing.defaultValue.isEmpty()) existing.defaultValue = p.defaultValue;
                }
            }
        }
        return all;
    }

    /** Substitutes values (falling back to defaults) and strips full-line comments starting with * or ". */
    public static String apply(String sql, Map<String, String> values) {
        Matcher m = P.matcher(sql);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            Set<String> mods = new LinkedHashSet<>();
            if (m.group(2) != null) {
                for (String mod : m.group(2).split("[,\\s]+")) {
                    if (!mod.isBlank()) mods.add(mod.trim().toLowerCase(Locale.ROOT));
                }
            }
            String v = values.get(name);
            if (v == null || v.isEmpty()) v = m.group(3) == null ? "" : m.group(3).trim();
            m.appendReplacement(sb, Matcher.quoteReplacement(render(v, mods)));
        }
        m.appendTail(sb);
        return stripComments(sb.toString());
    }

    private static String render(String v, Set<String> mods) {
        boolean upper = mods.contains("upper");
        boolean raw = mods.contains("raw");
        if (mods.contains("list")) {
            List<String> items = new ArrayList<>();
            for (String it : v.trim().split("[,;\\s]+")) {
                if (it.isEmpty()) continue;
                String s = upper ? it.toUpperCase(Locale.ROOT) : it;
                if (s.length() >= 2 && s.startsWith("'") && s.endsWith("'")) s = s.substring(1, s.length() - 1);
                items.add("'" + s.replace("'", "''") + "'");
            }
            return items.isEmpty() ? "''" : String.join(", ", items);
        }
        String s = v.trim();
        if (upper) s = s.toUpperCase(Locale.ROOT);
        return raw ? s : s.replace("'", "''");
    }

    static String stripComments(String sql) {
        StringBuilder sb = new StringBuilder();
        for (String line : sql.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("*") || t.startsWith("\"")) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString().trim();
    }
}
