package com.queryvault.adt.code;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.queryvault.adt.code.CodeObject.Part;

/** Reads the source of one object, using the same addresses as the ADT editors. */
public final class CodeFetcher {

    /** Reads the text behind one ADT address. */
    public interface Source {
        String get(String path) throws Exception;
    }

    /** The server answered that there is nothing at this address. */
    public static final class Missing extends Exception {
        private static final long serialVersionUID = 1L;

        public Missing(String msg, Throwable cause) { super(msg, cause); }
    }

    private static final String ADT = "/sap/bc/adt/";

    private final Source source;
    private final CodeResolver.Sql sql;

    public CodeFetcher(Source source, CodeResolver.Sql sql) {
        this.source = source;
        this.sql = sql;
    }

    /** Fills parts, or error if nothing could be read. */
    public void fetch(CodeObject o) {
        if (o.type == null || o.error != null) return;
        try {
            switch (o.type) {
                case CLAS:
                    fetchClass(o);
                    break;
                case FUGR:
                    fetchGroup(o);
                    break;
                case FUNC:
                    if (o.group.isEmpty()) throw new Missing("Function module not found", null);
                    main(o, "function module", ADT + "functions/groups/" + enc(o.group) + "/fmodules/" + enc(o.name));
                    o.notes.add("function group " + o.group);
                    break;
                default:
                    main(o, "main", addresses(o));
            }
        } catch (Missing e) {
            o.error = "Not found" + (o.inactive ? "" : " (no active version)") + ". Check the name and type.";
        } catch (Exception e) {
            o.error = CodeResolver.message(e);
        }
    }

    private static String[] addresses(CodeObject o) {
        String n = enc(o.name);
        switch (o.type) {
            case INTF:
                return new String[] { ADT + "oo/interfaces/" + n };
            case PROG:
                return new String[] { ADT + "programs/programs/" + n, ADT + "programs/includes/" + n };
            case INCL: {
                String group = CodeResolver.groupOfInclude(o.name);
                List<String> a = new ArrayList<>(List.of(ADT + "programs/includes/" + n, ADT + "programs/programs/" + n));
                if (group != null) a.add(1, ADT + "functions/groups/" + enc(group) + "/includes/" + n);
                return a.toArray(new String[0]);
            }
            case DDLS:
                return new String[] { ADT + "ddic/ddl/sources/" + n };
            case DCLS:
                return new String[] { ADT + "acm/dcl/sources/" + n };
            case DDLX:
                return new String[] { ADT + "ddic/ddlx/sources/" + n };
            case BDEF:
                return new String[] { ADT + "bo/behaviordefinitions/" + n };
            case SRVD:
                return new String[] { ADT + "ddic/srvd/sources/" + n };
            case TABL: {
                String table = ADT + "ddic/tables/" + n;
                String structure = ADT + "ddic/structures/" + n;
                boolean isStructure = o.tableClass.equals("INTTAB") || o.tableClass.equals("APPEND");
                return isStructure ? new String[] { structure, table } : new String[] { table, structure };
            }
            default:
                throw new IllegalStateException("No address for " + o.type);
        }
    }

    // ------------------------------------------------------------------ classes

    private void fetchClass(CodeObject o) throws Exception {
        String base = ADT + "oo/classes/" + enc(o.name);
        main(o, "main [Eclipse tab: Global Class]", base);
        Map<String, String> absent = new LinkedHashMap<>(); // include name in SAP -> part
        include(o, "local definitions [Eclipse tab: Class-relevant Local Types]", base + "/includes/definitions", "CCDEF", absent);
        include(o, "local implementations [Eclipse tab: Local Types]", base + "/includes/implementations", "CCIMP", absent);
        include(o, "macros [Eclipse tab: Macros]", base + "/includes/macros", "CCMAC", absent);
        int before = o.parts.size() + o.partErrors.size();
        if (o.tests) include(o, "test classes [Eclipse tab: Test Classes]", base + "/includes/testclasses", "CCAU", absent);
        boolean noTests = o.parts.size() + o.partErrors.size() == before;
        if (!absent.isEmpty()) noTests &= !reportAbsent(o, absent);
        if (o.tests && noTests) o.notes.add("no test classes");
    }

    /**
     * ADT answered "not found" for these parts. That is normal if the class has no such include, so SAP's list of
     * programs decides: a part that exists there is reported. Returns false only if it is certain that no test classes are missing.
     */
    private boolean reportAbsent(CodeObject o, Map<String, String> absent) {
        String names = absent.keySet().stream().map(CodeResolver::lit).collect(Collectors.joining(", "));
        boolean tests = false;
        try {
            for (String[] r : sql.run("SELECT name FROM trdir\n WHERE name IN ( " + names + " )", 10).rows) {
                String n = r[0].trim();
                if (!absent.containsKey(n)) continue;
                o.partErrors.add("could not read " + absent.get(n) + ": ADT did not find it, but SAP has the include " + n);
                tests |= n.endsWith("CCAU");
            }
        } catch (Exception e) {
            o.notes.add("could not check if there are more local parts (" + String.join(", ", absent.values()) + ")");
            return true; // unknown, so don't claim that there are no tests
        }
        return tests;
    }

    /** A class include that doesn't exist goes to {@code absent}; any other failure is reported, so nothing goes missing silently. */
    private void include(CodeObject o, String title, String address, String suffix, Map<String, String> absent) {
        try {
            String text = read(o, address);
            if (!isEmptyTemplate(text)) o.parts.add(new Part(title, text));
        } catch (Missing e) {
            absent.put(o.name + "=".repeat(Math.max(0, 30 - o.name.length())) + suffix, plain(title));
        } catch (Exception e) {
            o.partErrors.add("could not read " + plain(title) + ": " + CodeResolver.message(e));
        }
    }

    private static String plain(String title) { return title.replaceAll("\\s*\\[.*", ""); }

    /** New classes contain only SAP's generated comment lines ("*"* use this source file for ...") in their includes. */
    static boolean isEmptyTemplate(String text) {
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("*\"*")) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ function groups

    private void fetchGroup(CodeObject o) throws Exception {
        String base = ADT + "functions/groups/" + enc(o.name);
        int slash = o.name.lastIndexOf('/');
        String ns = o.name.substring(0, slash + 1);
        String plain = o.name.substring(slash + 1);
        String program = ns + "SAPL" + plain;
        String prefix = ns + "L" + plain;
        main(o, "main program " + program, base);

        Set<String> includes = new LinkedHashSet<>();
        try {
            for (String[] r : sql.run("SELECT name FROM trdir\n WHERE name LIKE " + CodeResolver.lit(prefix + "%"), 2000).rows) {
                String n = r[0].trim();
                // exactly three more characters; a longer rest belongs to another group with a similar name
                if (n.startsWith(prefix) && n.length() == prefix.length() + 3) includes.add(n);
            }
        } catch (Exception e) {
            o.partErrors.add("could not list the includes: " + CodeResolver.message(e));
        }
        List<String> sorted = new ArrayList<>(includes);
        sorted.sort((a, b) -> rank(a, prefix) != rank(b, prefix) ? rank(a, prefix) - rank(b, prefix) : a.compareTo(b));
        for (String n : sorted) {
            String suffix = n.substring(prefix.length());
            if (suffix.matches("U(XX|\\d\\d)")) continue;      // generated frame of the function modules read below
            if (suffix.contains("$")) continue;                // generated copy of a function module's interface
            if (suffix.equals("T99") && !o.tests) continue;    // local test classes
            part(o, "include " + n, base + "/includes/" + enc(n));
        }
        try {
            List<String> modules = new ArrayList<>();
            for (String[] r : sql.run("SELECT funcname FROM enlfdir\n WHERE area = " + CodeResolver.lit(o.name), 2000).rows) {
                modules.add(r[0].trim());
            }
            modules.sort(null);
            for (String f : modules) part(o, "function module " + f, base + "/fmodules/" + enc(f));
        } catch (Exception e) {
            o.partErrors.add("could not list the function modules: " + CodeResolver.message(e));
        }
    }

    private static int rank(String include, String prefix) { return include.equals(prefix + "TOP") ? 0 : 1; }

    private void part(CodeObject o, String title, String address) {
        try {
            o.parts.add(new Part(title, read(o, address)));
        } catch (Exception e) {
            o.partErrors.add("could not read " + title + ": " + CodeResolver.message(e));
        }
    }

    // ------------------------------------------------------------------ reading

    /** Reads the main source from the first address that has one. */
    private void main(CodeObject o, String title, String... addresses) throws Exception {
        Exception first = null;
        for (String a : addresses) {
            try {
                String text = read(o, a);
                if (text.isBlank()) throw new Missing("The source is empty", null);
                o.parts.add(new Part(title, text));
                return;
            } catch (Exception e) {
                // keep the most telling reason: "not authorized" beats "not found at the other address"
                if (first == null || first instanceof Missing && !(e instanceof Missing)) first = e;
            }
        }
        throw first;
    }

    private String read(CodeObject o, String address) throws Exception {
        String path = address.contains("/oo/classes/") && address.contains("/includes/") ? address : address + "/source/main";
        String text = source.get(path + "?version=" + (o.inactive ? "inactive" : "active"));
        return normalize(text);
    }

    /** Unix line ends, no byte order mark, no empty lines at the end: the same text gives the same line numbers everywhere. */
    static String normalize(String text) {
        String t = text == null ? "" : text;
        if (t.startsWith("\uFEFF")) t = t.substring(1);
        return t.replace("\r\n", "\n").replace('\r', '\n').stripTrailing();
    }

    /** ADT addresses use lower-case names; everything special is percent-encoded, e.g. /NSP/CL_X -> %2fnsp%2fcl_x. */
    static String enc(String name) {
        StringBuilder sb = new StringBuilder();
        for (byte b : name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '~') sb.append(c);
            else sb.append('%').append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
