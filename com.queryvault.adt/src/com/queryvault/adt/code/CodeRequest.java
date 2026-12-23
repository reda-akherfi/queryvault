package com.queryvault.adt.code;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.queryvault.adt.model.Chain;

/**
 * The content of one "#qv code" block. One selector per line:
 *
 * <pre>
 * CLAS ZCL_A, ZCL_B            one or more objects of a type
 * CLAS ZCL_US_NEX*  tests=yes  wildcard, with an option for this line only
 * CLAS {{@Query name.COLUMN}}  names returned by a query of the same batch
 * TRANSPORT DEVK901548         everything with source code in a request (with its tasks) or a task
 * PACKAGE ZSET_US_5838         everything with source code in a package
 * </pre>
 *
 * Lines starting with * or " are comments.
 */
public final class CodeRequest {

    public static final int DEFAULT_MAX = 50;

    public enum Kind { OBJECT, TRANSPORT, PACKAGE, INVALID }

    /** One line of the block. */
    public static final class Selector {
        public Kind kind = Kind.INVALID;
        public CodeType type;
        /** Upper-case names or wildcards; filled from {@link #refs} at run time as well. */
        public final List<String> names = new ArrayList<>();
        public final List<Chain.Ref> refs = new ArrayList<>();
        public boolean tests;
        public boolean inactive;
        public String line = "";
        /** Why the line can't be used (kind INVALID). */
        public String problem = "";
    }

    private static final Pattern LINE_OPTION = Pattern.compile("\\b(tests?|version)\\s*=\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REF = Pattern.compile("\\{\\{\\s*@[^{}]*\\}\\}");

    public String name = "";
    public int max = DEFAULT_MAX;
    public final List<Selector> selectors = new ArrayList<>();

    /** @param tests default for lines without their own tests= option; the same goes for {@code inactive} */
    public static CodeRequest parse(String name, String text, int max, boolean tests, boolean inactive) {
        CodeRequest r = new CodeRequest();
        r.name = name;
        r.max = max > 0 ? max : DEFAULT_MAX;
        for (String raw : (text == null ? "" : text).split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("\"") || line.startsWith("```")) continue;
            r.selectors.add(selector(line, tests, inactive));
        }
        return r;
    }

    private static Selector selector(String line, boolean tests, boolean inactive) {
        Selector s = new Selector();
        s.line = line;
        s.tests = tests;
        s.inactive = inactive;
        String rest = line;

        Matcher o = LINE_OPTION.matcher(rest);
        while (o.find()) {
            if (o.group(1).toLowerCase(Locale.ROOT).startsWith("test")) s.tests = isYes(o.group(2));
            else s.inactive = isInactive(o.group(2));
        }
        rest = LINE_OPTION.matcher(rest).replaceAll(" ");

        s.refs.addAll(Chain.refs(rest));
        int written = 0;
        Matcher m = REF.matcher(rest);
        while (m.find()) written++;
        rest = REF.matcher(rest).replaceAll(" ").trim();

        String[] words = rest.split("[\\s,;]+");
        int i = 0;
        if (words.length > 0 && words[0].equalsIgnoreCase("R3TR")) i = 1;
        String head = i < words.length ? words[i++].toUpperCase(Locale.ROOT) : "";
        for (; i < words.length; i++) {
            String n = unquote(words[i]);
            if (!n.isEmpty()) s.names.add(n.toUpperCase(Locale.ROOT).replace('%', '*'));
        }

        if (head.equals("TRANSPORT") || head.equals("REQUEST") || head.equals("TASK") || head.equals("TR")) {
            s.kind = Kind.TRANSPORT;
        } else if (head.equals("PACKAGE") || head.equals("DEVC")) {
            s.kind = Kind.PACKAGE;
        } else {
            s.type = CodeType.of(head);
            if (s.type != null) s.kind = Kind.OBJECT;
        }
        if (s.kind == Kind.INVALID) {
            s.problem = "Unknown type \"" + head + "\". Use " + CodeType.names() + ", TRANSPORT or PACKAGE, followed by a name.";
        } else if (s.refs.size() < written) {
            s.kind = Kind.INVALID;
            s.problem = "The {{@...}} reference isn't readable. Write {{@Query name.COLUMN}}.";
        } else if (s.names.isEmpty() && s.refs.isEmpty()) {
            s.kind = Kind.INVALID;
            s.problem = "No name after " + head + ".";
        }
        return s;
    }

    public static boolean isYes(String v) {
        String t = v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
        return t.equals("yes") || t.equals("true") || t.equals("y") || t.equals("x") || t.equals("on");
    }

    public static boolean isInactive(String v) {
        return v != null && v.trim().equalsIgnoreCase("inactive");
    }

    private static String unquote(String s) {
        return s.replaceAll("^['\"]+|['\"]+$", "");
    }
}
