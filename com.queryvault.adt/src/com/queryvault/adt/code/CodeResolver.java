package com.queryvault.adt.code;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.queryvault.adt.code.CodeRequest.Kind;
import com.queryvault.adt.code.CodeRequest.Selector;
import com.queryvault.adt.model.Chain;
import com.queryvault.adt.result.QueryResult;

/**
 * Turns the lines of a "#qv code" block into a list of concrete objects on one system: expands wildcards,
 * transports and packages, removes duplicates, applies max= and looks up package and author.
 * All lookups are ordinary read-only SELECTs, sent the same way as the user's queries.
 */
public final class CodeResolver {

    /** Runs one SELECT. */
    public interface Sql {
        QueryResult run(String sql, int maxRows) throws Exception;
    }

    /** Supplies the values of a {{@Query name.COLUMN}} reference; the exception's message is shown to the user. */
    public interface Refs {
        List<String> values(Chain.Ref ref) throws Exception;
    }

    private static final int LOOKUP_ROWS = 5000;
    private static final int CHUNK = 200;

    private final Sql sql;
    private final Refs refs;
    private final Map<String, CodeObject> found = new LinkedHashMap<>();
    private final List<CodeObject> failed = new ArrayList<>();
    private final Set<String> withoutSource = new LinkedHashSet<>();

    public CodeResolver(Sql sql, Refs refs) {
        this.sql = sql;
        this.refs = refs;
    }

    /** Fills objects (still without source), withoutSource and leftOut of the result. */
    public void resolve(CodeRequest request, CodeResult result) {
        for (Selector s : request.selectors) {
            try {
                add(s);
            } catch (Exception e) {
                failed.add(CodeObject.failedLine(s.line, message(e)));
            }
        }
        List<CodeObject> all = new ArrayList<>(found.values());
        functionGroups(all);
        dropFunctionsOfWholeGroups(all);

        result.max = request.max;
        for (int i = 0; i < all.size(); i++) {
            CodeObject o = all.get(i);
            if (i < request.max) result.objects.add(o);
            else result.leftOut.add(o.typeName() + " " + o.name);
        }
        owners(result.objects);
        tableClasses(result.objects);
        result.objects.addAll(failed);
        result.withoutSource.addAll(withoutSource);
    }

    // ------------------------------------------------------------------ lines -> objects

    private void add(Selector s) throws Exception {
        if (s.kind == Kind.INVALID) {
            failed.add(CodeObject.failedLine(s.line, s.problem));
            return;
        }
        List<String> names = new ArrayList<>(s.names);
        for (Chain.Ref ref : s.refs) {
            List<String> values = refs.values(ref);
            for (String v : ref.mods.contains("first") && !values.isEmpty() ? values.subList(0, 1) : values) {
                if (!v.isBlank()) names.add(v.trim().toUpperCase(Locale.ROOT));
            }
        }
        for (String name : names) {
            switch (s.kind) {
                case TRANSPORT:
                    if (!transport(name, s)) failed.add(CodeObject.failedLine(s.line, "Transport " + name
                            + " doesn't exist on this system or contains no objects."));
                    break;
                case PACKAGE:
                    if (!packageObjects(name, s)) failed.add(CodeObject.failedLine(s.line, "Package " + name
                            + " doesn't exist on this system or contains no objects."));
                    break;
                default:
                    if (name.indexOf('*') < 0) put(s.type, name, s);
                    else if (!wildcard(s.type, name, s)) failed.add(CodeObject.failedLine(s.line,
                            "No " + s.type.name() + " matches " + name + " on this system."));
            }
        }
    }

    private void put(CodeType type, String name, Selector s) {
        CodeObject o = CodeObject.of(type, name, s.tests, s.inactive);
        CodeObject known = found.putIfAbsent(o.key(), o);
        if (known != null) known.tests |= s.tests;
    }

    private boolean wildcard(CodeType type, String name, Selector s) throws Exception {
        List<String[]> rows = type == CodeType.FUNC
                ? rows("SELECT funcname FROM enlfdir\n WHERE funcname LIKE " + like(name))
                : rows("SELECT obj_name FROM tadir\n WHERE pgmid = 'R3TR' AND object = '" + type.tadirType()
                        + "' AND delflag <> 'X'\n   AND obj_name LIKE " + like(name));
        Pattern exact = glob(name); // _ is a wildcard in LIKE, but not in the batch
        List<String> hits = new ArrayList<>();
        for (String[] r : rows) if (exact.matcher(r[0].trim()).matches()) hits.add(r[0].trim());
        hits.sort(null);
        for (String h : hits) put(type, h, s);
        return !hits.isEmpty();
    }

    private boolean transport(String trkorr, Selector s) throws Exception {
        List<String[]> rows = rows("SELECT DISTINCT pgmid, object, obj_name FROM e071\n WHERE trkorr = " + lit(trkorr)
                + "\n    OR trkorr IN ( SELECT trkorr FROM e070 WHERE strkorr = " + lit(trkorr) + " )");
        List<String[]> objects = new ArrayList<>(); // type, name
        List<String> reports = new ArrayList<>();
        for (String[] r : rows) {
            String object = r[1].trim();
            String name = r[2];
            switch (object) {
                case "METH":
                case "CINC":
                case "CPUB":
                case "CPRO":
                case "CPRI":
                case "CLSD":
                    objects.add(new String[] { "CLAS", className(name) });
                    break;
                case "INTD":
                    objects.add(new String[] { "INTF", className(name) });
                    break;
                case "FUGS":
                case "FUGT":
                    objects.add(new String[] { "FUGR", name.trim() });
                    break;
                case "TABD":
                case "TABT":
                    objects.add(new String[] { "TABL", name.trim() });
                    break;
                case "REPS":
                    reports.add(name.trim());
                    break;
                default:
                    objects.add(new String[] { object, name.trim() });
            }
        }
        objects.addAll(reports(reports));
        putAll(objects, s);
        return !rows.isEmpty();
    }

    private boolean packageObjects(String name, Selector s) throws Exception {
        String condition = name.indexOf('*') < 0 ? "= " + lit(name) : "LIKE " + like(name);
        Pattern exact = glob(name);
        List<String[]> objects = new ArrayList<>();
        for (String[] r : rows("SELECT object, obj_name, devclass FROM tadir\n WHERE pgmid = 'R3TR' AND delflag <> 'X'\n"
                + "   AND devclass " + condition)) {
            if (exact.matcher(r[2].trim()).matches()) objects.add(new String[] { r[0].trim(), r[1].trim() });
        }
        putAll(objects, s);
        return !objects.isEmpty();
    }

    /** Adds the objects of a transport or package in a stable order: by type, then by name. */
    private void putAll(List<String[]> objects, Selector s) {
        List<String[]> code = new ArrayList<>();
        Set<String> other = new LinkedHashSet<>();
        for (String[] o : objects) {
            CodeType t = exactType(o[0]);
            if (t != null) code.add(o);
            else other.add(o[0] + " " + o[1].replaceAll("\\s+", " "));
        }
        code.sort(Comparator.<String[]>comparingInt(o -> exactType(o[0]).ordinal()).thenComparing(o -> o[1]));
        for (String[] o : code) put(exactType(o[0]), o[1], s);
        List<String> sorted = new ArrayList<>(other);
        sorted.sort(null);
        withoutSource.addAll(sorted);
    }

    /** Only real SAP object types: a word like REPO is an alias in a batch, but something else in TADIR. */
    private static CodeType exactType(String object) {
        for (CodeType t : CodeType.values()) if (t.name().equals(object) && t != CodeType.INCL) return t;
        return null;
    }

    /** Changed report sources: includes of a function group (LGROUPTOP, SAPLGROUP) mean the whole group. */
    private List<String[]> reports(List<String> names) throws Exception {
        Map<String, String> groupOf = new HashMap<>();
        for (String n : names) {
            String g = groupOfInclude(n);
            if (g != null) groupOf.put(n, g);
        }
        Set<String> groups = new LinkedHashSet<>();
        for (List<String> chunk : chunks(groupOf.values())) {
            for (String[] r : rows("SELECT obj_name FROM tadir\n WHERE pgmid = 'R3TR' AND object = 'FUGR' AND obj_name IN ( "
                    + list(chunk) + " )")) groups.add(r[0].trim());
        }
        List<String[]> out = new ArrayList<>();
        for (String n : names) {
            String g = groupOf.get(n);
            out.add(g != null && groups.contains(g) ? new String[] { "FUGR", g } : new String[] { "PROG", n });
        }
        return out;
    }

    /** LZGROUPF01 or SAPLZGROUP -> ZGROUP, also with a namespace (/NSP/LGROUPTOP -> /NSP/GROUP); null if neither. */
    static String groupOfInclude(String include) {
        int slash = include.lastIndexOf('/');
        String ns = include.substring(0, slash + 1);
        String n = include.substring(slash + 1);
        if (n.startsWith("SAPL") && n.length() > 4) return ns + n.substring(4);
        if (n.startsWith("L") && n.length() > 4) return ns + n.substring(1, n.length() - 3);
        return null;
    }

    /** E071 stores class parts as the class name padded with blanks or = to 30 characters, then the part's name. */
    static String className(String objName) {
        String n = objName.length() > 30 ? objName.substring(0, 30) : objName;
        return n.replaceAll("[=\\s]+$", "").trim();
    }

    // ------------------------------------------------------------------ details (best effort: never fail the run)

    private void functionGroups(List<CodeObject> all) {
        Map<String, CodeObject> open = new HashMap<>();
        for (CodeObject o : all) if (o.type == CodeType.FUNC) open.put(o.name, o);
        for (List<String> chunk : chunks(open.keySet())) {
            try {
                for (String[] r : rows("SELECT funcname, area FROM enlfdir\n WHERE funcname IN ( " + list(chunk) + " )")) {
                    CodeObject o = open.get(r[0].trim());
                    if (o != null) o.group = r[1].trim();
                }
            } catch (Exception e) {
                for (String n : chunk) open.get(n).notes.add("function group lookup failed: " + message(e));
            }
        }
    }

    private static void dropFunctionsOfWholeGroups(List<CodeObject> all) {
        Set<String> groups = new LinkedHashSet<>();
        for (CodeObject o : all) if (o.type == CodeType.FUGR) groups.add(o.name + o.inactive);
        all.removeIf(o -> o.type == CodeType.FUNC && groups.contains(o.group + o.inactive));
    }

    private void owners(List<CodeObject> objects) {
        Map<String, List<CodeObject>> byType = new LinkedHashMap<>();
        for (CodeObject o : objects) {
            if (o.type == CodeType.FUNC) byType.computeIfAbsent("FUGR", k -> new ArrayList<>()).add(o);
            else byType.computeIfAbsent(o.type.tadirType(), k -> new ArrayList<>()).add(o);
        }
        for (Map.Entry<String, List<CodeObject>> e : byType.entrySet()) {
            try {
                Map<String, String[]> entries = tadir(e.getKey(), e.getValue());
                if (e.getKey().equals("DDLS")) cdsEntities(e.getValue(), entries);
                for (CodeObject o : e.getValue()) {
                    String[] t = entries.get(tadirName(o));
                    if (t == null) continue;
                    o.packageName = t[1].trim();
                    o.author = t[2].trim();
                }
            } catch (Exception ex) {
                // package and author are only informative
            }
        }
    }

    private static String tadirName(CodeObject o) { return o.type == CodeType.FUNC ? o.group : o.name; }

    private Map<String, String[]> tadir(String type, List<CodeObject> objects) throws Exception {
        Set<String> names = new LinkedHashSet<>();
        for (CodeObject o : objects) if (!tadirName(o).isEmpty()) names.add(tadirName(o));
        Map<String, String[]> out = new HashMap<>();
        for (List<String> chunk : chunks(names)) {
            for (String[] r : rows("SELECT obj_name, devclass, author FROM tadir\n WHERE pgmid = 'R3TR' AND object = '" + type
                    + "' AND obj_name IN ( " + list(chunk) + " )")) out.put(r[0].trim(), r);
        }
        return out;
    }

    /** A CDS view may be asked for by its entity or SQL view name; the source is stored under the DDL source name. */
    private void cdsEntities(List<CodeObject> views, Map<String, String[]> entries) throws Exception {
        Map<String, CodeObject> unknown = new HashMap<>();
        for (CodeObject o : views) if (!entries.containsKey(o.name)) unknown.put(o.name, o);
        List<CodeObject> renamed = new ArrayList<>();
        for (List<String> chunk : chunks(unknown.keySet())) {
            for (String[] r : rows("SELECT DISTINCT objectname, ddlname FROM ddldependency\n WHERE objectname IN ( "
                    + list(chunk) + " )")) {
                CodeObject o = unknown.get(r[0].trim());
                String ddl = r[1].trim();
                if (o == null || ddl.isEmpty() || ddl.equals(o.name)) continue;
                o.notes.add("asked for as " + o.name);
                o.name = ddl;
                renamed.add(o);
            }
        }
        if (!renamed.isEmpty()) entries.putAll(tadir("DDLS", renamed));
    }

    private void tableClasses(List<CodeObject> objects) {
        Map<String, CodeObject> tables = new HashMap<>();
        for (CodeObject o : objects) if (o.type == CodeType.TABL) tables.put(o.name, o);
        for (List<String> chunk : chunks(tables.keySet())) {
            try {
                for (String[] r : rows("SELECT tabname, tabclass FROM dd02l\n WHERE tabname IN ( " + list(chunk) + " )")) {
                    CodeObject o = tables.get(r[0].trim());
                    if (o != null) o.tableClass = r[1].trim();
                }
            } catch (Exception e) {
                // both addresses are tried when the class is unknown
            }
        }
    }

    // ------------------------------------------------------------------ SQL helpers

    private List<String[]> rows(String statement) throws Exception {
        return sql.run(statement, LOOKUP_ROWS).rows;
    }

    static String lit(String s) { return "'" + s.replace("'", "''") + "'"; }

    private static String like(String wildcard) { return lit(wildcard.replace('*', '%')); }

    static String list(Collection<String> names) {
        List<String> items = new ArrayList<>();
        for (String n : names) items.add(lit(n));
        return Chain.wrap(items);
    }

    private static List<List<String>> chunks(Collection<String> names) {
        List<String> all = new ArrayList<>(new LinkedHashSet<>(names));
        all.sort(null);
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) out.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        return out;
    }

    private static Pattern glob(String wildcard) {
        StringBuilder sb = new StringBuilder();
        for (char c : wildcard.toCharArray()) sb.append(c == '*' ? ".*" : Pattern.quote(String.valueOf(c)));
        return Pattern.compile(sb.toString());
    }

    static String message(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
    }
}
