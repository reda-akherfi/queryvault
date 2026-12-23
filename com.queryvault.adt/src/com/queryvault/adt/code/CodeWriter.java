package com.queryvault.adt.code;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.queryvault.adt.code.CodeObject.Part;

/**
 * Writes the code of a run:
 *
 * <pre>
 *   code\DEV_100\ZCL_X.clas.abap   one clean file per object
 *   ALL_CODE.txt                   everything in one file: an index, then every source with line numbers
 *   ALL_CODE_1.txt, _2.txt ...     instead, if it would get too large; never split inside an object
 * </pre>
 */
public final class CodeWriter {

    public static final String BUNDLE = "ALL_CODE.txt";
    public static final String FOLDER = "code";
    /** Target size of one combined file; a single larger object still stays in one piece. */
    static final int FILE_LIMIT = 300_000;

    private CodeWriter() {}

    // ------------------------------------------------------------------ individual files

    /** Writes one file per object and records its path in {@link CodeObject#file}. */
    public static void writeObjects(File runFolder, CodeResult r) throws Exception {
        String system = fileName(r.sid.isEmpty() ? r.projectName : r.sid + "_" + r.client);
        File dir = new File(new File(runFolder, FOLDER), system);
        r.folder = runFolder;
        for (CodeObject o : r.objects) {
            if (!o.hasSource()) continue;
            Files.createDirectories(dir.toPath());
            String name = fileName(o.name) + (o.inactive ? ".inactive" : "") + "." + o.type.extension;
            Files.write(new File(dir, name).toPath(), plain(o).getBytes(StandardCharsets.UTF_8));
            o.file = FOLDER + File.separator + system + File.separator + name;
        }
    }

    /** The source as it is; further parts follow after a comment line naming them. */
    static String plain(CodeObject o) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < o.parts.size(); i++) {
            Part p = o.parts.get(i);
            if (i > 0) sb.append('\n').append(o.type.comment()).append(" ===== ").append(p.title).append(" =====\n");
            sb.append(p.source).append('\n');
        }
        return sb.toString();
    }

    /** abapGit writes the / of a namespace as #; other characters Windows doesn't allow become _. */
    static String fileName(String s) {
        return s.replace('/', '#').replaceAll("[\\\\:*?\"<>|\\x00-\\x1f]", "_").trim();
    }

    // ------------------------------------------------------------------ combined file

    /** One line of the index, and the object's text if it is written out. */
    private static final class Entry {
        int number;
        String status;
        String system;
        CodeObject object;
        String note;
        String body = "";
        int file;
    }

    /** Writes the combined file(s) and returns the first one. */
    public static File writeCombined(File runFolder, List<CodeResult> results, String title) throws Exception {
        List<String> files = combined(results, title, FILE_LIMIT);
        File first = null;
        for (int i = 0; i < files.size(); i++) {
            File f = new File(runFolder, name(i, files.size()));
            Files.write(f.toPath(), files.get(i).getBytes(StandardCharsets.UTF_8));
            if (first == null) first = f;
        }
        return first;
    }

    /** The combined text without splitting, for the clipboard. */
    public static String toText(List<CodeResult> results, String title) {
        return combined(results, title, Integer.MAX_VALUE).get(0);
    }

    private static String name(int index, int count) {
        return count == 1 ? BUNDLE : "ALL_CODE_" + (index + 1) + ".txt";
    }

    static List<String> combined(List<CodeResult> results, String title, int limit) {
        List<Entry> entries = entries(results);

        int files = 1;
        long size = 0;
        for (Entry e : entries) {
            if (e.body.isEmpty()) continue;
            long bytes = e.body.getBytes(StandardCharsets.UTF_8).length;
            if (size > 0 && size + bytes > limit) {
                files++;
                size = 0;
            }
            size += bytes;
            e.file = files;
        }

        List<String> out = new ArrayList<>();
        for (int f = 1; f <= files; f++) {
            StringBuilder sb = new StringBuilder();
            sb.append("QUERY VAULT CODE EXTRACT (format 1)\n");
            sb.append("run:     ").append(title == null ? "" : title).append('\n');
            sb.append("created: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append('\n');
            if (files > 1) {
                sb.append("file:    ").append(f).append(" of ").append(files);
                if (f > 1) sb.append(" (the index is in ").append(name(0, files)).append(")");
                sb.append('\n');
            }
            if (f == 1) {
                sb.append("Source lines are \"number| code\". Numbers restart at 1 in every part and match the Eclipse editor.\n\n");
                index(sb, results, entries, files);
            }
            for (Entry e : entries) if (e.file == f) sb.append('\n').append(e.body);
            out.add(sb.toString());
        }
        return out;
    }

    private static List<Entry> entries(List<CodeResult> results) {
        // the same object can be in several blocks of one system: keep the most complete copy, in first position
        Map<String, Entry> unique = new LinkedHashMap<>();
        for (CodeResult r : results) {
            for (CodeObject o : r.objects) {
                Entry e = new Entry();
                e.system = r.systemLabel;
                e.object = o;
                Entry known = unique.putIfAbsent(r.systemLabel + "|" + r.projectName + "|" + o.key(), e);
                if (known != null && o.parts.size() > known.object.parts.size()) known.object = o;
            }
        }
        List<Entry> out = new ArrayList<>(unique.values());
        Map<String, Entry> firstCopy = new LinkedHashMap<>();
        int n = 0;
        for (Entry e : out) {
            CodeObject o = e.object;
            e.number = ++n;
            e.status = o.status();
            e.note = o.remark();
            if (!o.hasSource()) continue;
            Entry first = firstCopy.putIfAbsent(o.key(), e);
            if (first != null && first.object.fingerprint().equals(o.fingerprint())) {
                if (o.status().equals("ok")) e.status = "same";
                e.note = join("identical to #" + first.number + " (" + first.system + "), not repeated", e.note);
                continue;
            }
            if (first != null) e.note = join("differs from #" + first.number + " (" + first.system + ")", e.note);
            e.body = body(e);
        }
        return out;
    }

    private static String join(String a, String b) { return b.isEmpty() ? a : a + "; " + b; }

    private static String body(Entry e) {
        CodeObject o = e.object;
        StringBuilder sb = new StringBuilder();
        sb.append("=== OBJECT ").append(e.number).append(": ").append(o.typeName()).append(' ').append(o.name).append(" | ")
                .append(e.system).append(" | ").append(o.inactive ? "inactive" : "active").append(" ===\n");
        for (String problem : o.partErrors) sb.append("!!! ").append(problem.replaceAll("\\s*\\n\\s*", " ")).append('\n');
        for (Part p : o.parts) {
            sb.append("--- part: ").append(p.title).append(" ---\n");
            String[] lines = p.source.split("\n", -1);
            int width = String.valueOf(lines.length).length();
            for (int i = 0; i < lines.length; i++) {
                String number = String.valueOf(i + 1);
                for (int k = number.length(); k < width; k++) sb.append(' ');
                sb.append(number).append('|');
                if (!lines[i].isEmpty()) sb.append(' ').append(lines[i]);
                sb.append('\n');
            }
        }
        return sb.append("=== END OBJECT ").append(e.number).append(" ===\n").toString();
    }

    // ------------------------------------------------------------------ index

    private static void index(StringBuilder sb, List<CodeResult> results, List<Entry> entries, int files) {
        sb.append("=== INDEX ===\n");
        List<String[]> table = new ArrayList<>();
        table.add(new String[] { "#", "STATUS", "SYSTEM", "TYPE", "NAME", "LINES", "PACKAGE", "AUTHOR", files > 1 ? "FILE" : "", "NOTE" });
        for (Entry e : entries) {
            CodeObject o = e.object;
            table.add(new String[] { String.valueOf(e.number), e.status, e.system, o.typeName(), o.name,
                    o.hasSource() ? String.valueOf(o.lines()) : "-", dash(o.packageName), dash(o.author),
                    files > 1 ? (e.file > 0 ? String.valueOf(e.file) : "-") : "", e.note });
        }
        table(sb, table);
        for (CodeResult r : results) {
            String where = r.systemLabel + ", block \"" + r.blockName + "\"";
            if (r.error != null) sb.append("\nBLOCK FAILED (").append(where).append("): ").append(r.error.replaceAll("\\s*\\n\\s*", " ")).append('\n');
            for (String n : r.notes) sb.append("\nNOTE (").append(where).append("): ").append(n).append('\n');
            List<String> leftOut = new ArrayList<>(r.leftOut);
            for (Entry e : entries) { // another block may have read it
                if (e.system.equals(r.systemLabel) && e.object.hasSource()) leftOut.remove(e.object.typeName() + " " + e.object.name);
            }
            if (!leftOut.isEmpty()) {
                sb.append("\nLEFT OUT, max=").append(r.max).append(" reached (").append(where).append("): ")
                        .append(leftOut.size()).append(" more objects: ").append(String.join(", ", leftOut)).append('\n');
            }
            if (!r.withoutSource.isEmpty()) {
                sb.append("\nNO SOURCE CODE, use queries for these (").append(where).append("): ")
                        .append(String.join(", ", r.withoutSource)).append('\n');
            }
        }
        sb.append("=== END INDEX ===\n");
    }

    private static String dash(String s) { return s.isEmpty() ? "-" : s; }

    private static void table(StringBuilder sb, List<String[]> rows) {
        int columns = rows.get(0).length;
        int[] width = new int[columns];
        for (String[] r : rows) for (int c = 0; c < columns - 1; c++) width[c] = Math.max(width[c], r[c].length());
        for (String[] r : rows) {
            StringBuilder line = new StringBuilder();
            for (int c = 0; c < columns; c++) {
                if (c < columns - 1 && width[c] == 0) continue; // unused column
                line.append(r[c]);
                if (c < columns - 1) for (int k = r[c].length(); k < width[c] + 2; k++) line.append(' ');
            }
            sb.append(line.toString().stripTrailing()).append('\n');
        }
    }
}
