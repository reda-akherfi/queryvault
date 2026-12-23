package com.queryvault.adt.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pasted batch of queries ("quick mode"). Format, one directive per line:
 *
 * <pre>
 * #qv batch Investigate DEVK901548  systems=DEV/100,DEV/110  rows=500
 * #qv query Transport header
 * SELECT ... FROM e070 ...
 *
 * #qv query Same request in QUAL  systems=QUAL/100
 * SELECT ...
 *
 * #qv code Sources to review  max=50  tests=yes
 * CLAS ZCL_X
 * TRANSPORT DEVK901548
 * </pre>
 *
 * <ul>
 * <li>{@code #qv batch} (optional): title and defaults for the whole batch.</li>
 * <li>{@code #qv query} starts a query; everything until the next directive is its SQL.</li>
 * <li>{@code #qv code} starts a list of objects whose source code is read, one per line.
 *     Options: {@code systems=}, {@code max=} (number of objects), {@code tests=yes}, {@code version=inactive}.</li>
 * <li>{@code systems=} accepts DEV/100, DEV (every client of DEV), the ABAP project name, or * (all open systems).
 *     Without it, the batch's systems are used, else the systems ticked in the vault.</li>
 * <li>{@code rows=} sets the row limit (default 500).</li>
 * <li>Markdown fences (```), and text with no directives at all, are accepted: plain SQL becomes one query.</li>
 * </ul>
 */
public final class QuickBatch {

    public static final int DEFAULT_ROWS = 500;
    private static final Pattern DIRECTIVE = Pattern.compile("^\\s*#\\s*qv\\s+(batch|query|code)\\b(.*)$", Pattern.CASE_INSENSITIVE);
    // value: "quoted", or a comma-separated list that may have spaces after the commas (DEV/100, DEV/110)
    private static final Pattern OPTION = Pattern.compile(
            "\\b(systems|system|sys|rows|maxrows)\\s*=\\s*(\"[^\"]*\"|[^\\s,=]+(?:\\s*,\\s*(?![A-Za-z]+\\s*=)[^\\s,=]+)*)",
            Pattern.CASE_INSENSITIVE);

    // "#qv code" lines have their own options; for queries, max= or tests= stay part of the name as before
    private static final Pattern CODE_OPTION = Pattern.compile(OPTION.pattern().replace("rows|maxrows", "rows|maxrows|max|tests?|version"),
            Pattern.CASE_INSENSITIVE);

    /** One "#qv code" block: the objects whose source code to read. */
    public static final class CodeBlock {
        public String name = "";
        /** One object, wildcard, TRANSPORT or PACKAGE per line; see com.queryvault.adt.code.CodeRequest. */
        public final StringBuilder lines = new StringBuilder();
        /** null = inherit from the batch / the ticked systems */
        public List<String> systems;
        /** Largest number of objects; -1 = default */
        public int max = -1;
        public boolean tests;
        public boolean inactive;

        public String text() { return lines.toString().trim(); }
    }

    public static final class Item {
        public String name = "";
        public final StringBuilder sql = new StringBuilder();
        /** null = inherit from the batch / the ticked systems */
        public List<String> systems;
        public int rows = -1;

        public String sqlText() { return sql.toString().trim(); }
    }

    public String title = "";
    public List<String> systems;
    public int rows = DEFAULT_ROWS;
    public final List<Item> items = new ArrayList<>();
    public final List<CodeBlock> codeBlocks = new ArrayList<>();
    public String source = "";

    /** True if the text has at least one #qv directive. */
    public static boolean hasDirectives(String text) {
        if (text == null) return false;
        for (String line : text.split("\\r?\\n")) {
            if (DIRECTIVE.matcher(line).find()) return true;
        }
        return false;
    }

    /** True if text without directives still looks like one SQL statement (so random clipboard text is not run). */
    public static boolean looksLikeSql(String text) {
        if (text == null) return false;
        for (String line : text.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("```") || t.startsWith("*") || t.startsWith("\"")) continue;
            String u = t.toUpperCase(Locale.ROOT);
            return u.startsWith("SELECT ") || u.equals("SELECT") || u.startsWith("WITH ");
        }
        return false;
    }

    public static QuickBatch parse(String text) {
        QuickBatch b = new QuickBatch();
        b.source = text == null ? "" : text;
        Item current = null;
        CodeBlock code = null;
        for (String line : b.source.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("```")) continue; // markdown code fence
            Matcher d = DIRECTIVE.matcher(line);
            if (d.find()) {
                String kind = d.group(1).toLowerCase(Locale.ROOT);
                String rest = d.group(2);
                if (kind.equals("code")) {
                    code = codeBlock(rest);
                    b.codeBlocks.add(code);
                    current = null;
                    continue;
                }
                code = null;
                List<String> systems = null;
                int rows = -1;
                Matcher o = OPTION.matcher(rest);
                StringBuffer name = new StringBuffer();
                while (o.find()) {
                    String key = o.group(1).toLowerCase(Locale.ROOT);
                    String val = unquote(o.group(2));
                    if (key.startsWith("sys")) systems = splitSystems(val);
                    else rows = parseRows(val);
                    o.appendReplacement(name, "");
                }
                o.appendTail(name);
                String label = unquote(name.toString().trim().replaceAll("\\s+", " ")
                        .replaceAll("^[\\s,;]+|[\\s,;]+$", ""));
                if (kind.equals("batch")) {
                    b.title = label;
                    if (systems != null) b.systems = systems;
                    if (rows > 0) b.rows = rows;
                } else {
                    current = new Item();
                    current.name = label;
                    current.systems = systems;
                    current.rows = rows;
                    b.items.add(current);
                }
                continue;
            }
            if (code != null) {
                code.lines.append(line).append('\n');
                continue;
            }
            if (current == null) {
                if (t.isEmpty()) continue;
                current = new Item(); // SQL before any "#qv query" line
                b.items.add(current);
            }
            current.sql.append(line).append('\n');
        }
        b.items.removeIf(i -> i.sqlText().isEmpty());
        for (int i = 0; i < b.items.size(); i++) {
            Item it = b.items.get(i);
            if (it.name.isEmpty()) it.name = "Query " + (i + 1);
            if (it.rows <= 0) it.rows = b.rows;
        }
        b.codeBlocks.removeIf(c -> c.text().isEmpty());
        for (int i = 0; i < b.codeBlocks.size(); i++) {
            if (b.codeBlocks.get(i).name.isEmpty()) b.codeBlocks.get(i).name = "Code " + (i + 1);
        }
        if (b.title.isEmpty() && b.items.isEmpty() && b.codeBlocks.size() == 1) b.title = b.codeBlocks.get(0).name;
        if (b.title.isEmpty()) b.title = b.items.size() == 1 ? b.items.get(0).name : "Quick batch";
        return b;
    }

    private static CodeBlock codeBlock(String rest) {
        CodeBlock c = new CodeBlock();
        Matcher o = CODE_OPTION.matcher(rest);
        StringBuilder name = new StringBuilder();
        while (o.find()) {
            String key = o.group(1).toLowerCase(Locale.ROOT);
            String val = unquote(o.group(2));
            if (key.startsWith("sys")) c.systems = splitSystems(val);
            else if (key.startsWith("test")) c.tests = val.matches("(?i)yes|true|y|x|on");
            else if (key.equals("version")) c.inactive = val.equalsIgnoreCase("inactive");
            else c.max = parseRows(val);
            o.appendReplacement(name, "");
        }
        o.appendTail(name);
        c.name = label(name.toString());
        return c;
    }

    private static String label(String s) {
        return unquote(s.trim().replaceAll("\\s+", " ").replaceAll("^[\\s,;]+|[\\s,;]+$", ""));
    }

    /** Systems for one item: its own, else the batch's, else null (= caller uses the ticked systems). */
    public List<String> systemsFor(Item it) {
        return it.systems != null ? it.systems : systems;
    }

    /** The same for a code block. */
    public List<String> systemsFor(CodeBlock c) {
        return c.systems != null ? c.systems : systems;
    }

    private static List<String> splitSystems(String v) {
        List<String> out = new ArrayList<>();
        for (String s : v.split("[,;\\s]+")) {
            if (!s.isBlank()) out.add(s.trim());
        }
        return out;
    }

    private static int parseRows(String v) {
        try {
            return Math.max(1, Integer.parseInt(v.trim()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
            return t.substring(1, t.length() - 1).trim();
        }
        return t;
    }

    @Override
    public String toString() {
        return title + " " + Arrays.toString(items.stream().map(i -> i.name).toArray());
    }
}
