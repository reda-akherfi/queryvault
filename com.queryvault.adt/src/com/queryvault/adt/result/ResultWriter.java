package com.queryvault.adt.result;

import java.io.File;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Result;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Writes a run as:
 *   results\yyyyMMdd_HHmmss\ALL_RESULTS.xml        one file with every result (the one to upload)
 *   results\yyyyMMdd_HHmmss\DEV_100__Query name.xml  one per system x query
 */
public final class ResultWriter {
    public static final String BUNDLE_NAME = "ALL_RESULTS.xml";

    private ResultWriter() {}

    /** The ALL_RESULTS.xml of the most recent run on disk, or null. Works across Eclipse restarts. */
    public static File latestBundle(File root) {
        File best = null;
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return null;
        for (File d : dirs) {
            File b = new File(d, BUNDLE_NAME);
            if (b.isFile() && (best == null || b.lastModified() > best.lastModified())) best = b;
        }
        return best;
    }

    public static File newRunFolder(File root) {
        return newRunFolder(root, null);
    }

    /** results\yyyyMMdd_HHmmss[ - title]: the title makes old runs easy to find in Explorer. */
    public static File newRunFolder(File root, String title) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        if (title != null && !title.isBlank()) {
            String t = safeFile(title);
            stamp += " - " + (t.length() > 60 ? t.substring(0, 60).trim() : t);
        }
        File dir = new File(root, stamp);
        for (int i = 2; dir.exists(); i++) dir = new File(root, stamp + "_" + i);
        dir.mkdirs();
        return dir;
    }

    public static final String BATCH_NAME = "batch.qv.txt";

    /** Writes all files (and, for quick runs, the pasted batch) and returns the bundle file. */
    public static File write(File dir, List<QueryResult> results, String title, String script) throws Exception {
        if (script != null && !script.isBlank()) {
            java.nio.file.Files.write(new File(dir, BATCH_NAME).toPath(),
                    script.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        File bundle = write(dir, results);
        if (title != null && !title.isBlank()) {
            Document doc = bundle(results);
            doc.getDocumentElement().setAttribute("title", title);
            transform(doc, new StreamResult(bundle));
        }
        return bundle;
    }

    /** Writes all files and returns the bundle file. */
    public static File write(File dir, List<QueryResult> results) throws Exception {
        Set<String> used = new HashSet<>();
        for (QueryResult r : results) {
            String base = safeFile((r.sid.isEmpty() ? r.projectName : r.sid + "_" + r.client) + "__" + r.queryName);
            String name = base;
            for (int i = 2; !used.add(name.toLowerCase()); i++) name = base + "_" + i;
            transform(bundle(List.of(r)), new StreamResult(new File(dir, name + ".xml")));
        }
        File b = new File(dir, BUNDLE_NAME);
        transform(bundle(results), new StreamResult(b));
        return b;
    }

    public static String toXmlString(List<QueryResult> results) throws Exception {
        StringWriter w = new StringWriter();
        transform(bundle(results), new StreamResult(w));
        return w.toString();
    }

    /** Compact tab-separated text, handy for pasting straight into a chat. */
    public static String toText(List<QueryResult> results) {
        StringBuilder sb = new StringBuilder();
        for (QueryResult r : results) {
            sb.append("### ").append(r.systemLabel).append(" | ").append(r.queryName);
            if (!r.params.isEmpty()) sb.append(" | ").append(r.params);
            sb.append('\n');
            if (!r.ok()) {
                sb.append("ERROR: ").append(r.error).append("\n\n");
                continue;
            }
            sb.append(String.join("\t", r.columns)).append('\n');
            for (String[] row : r.rows) {
                for (int i = 0; i < row.length; i++) {
                    if (i > 0) sb.append('\t');
                    sb.append(row[i] == null ? "" : row[i].replace('\t', ' ').replace('\n', ' '));
                }
                sb.append('\n');
            }
            sb.append("(").append(r.rows.size()).append(" rows");
            if (!r.totalRows.isEmpty()) sb.append(", total ").append(r.totalRows);
            if (r.truncated) sb.append(", ROW LIMIT: ").append(r.truncationNote());
            sb.append(")\n\n");
        }
        return sb.toString();
    }

    private static Document bundle(List<QueryResult> results) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = doc.createElement("queryVaultRun");
        root.setAttribute("created", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date()));
        doc.appendChild(root);
        for (QueryResult r : results) {
            Element e = doc.createElement("result");
            e.setAttribute("system", r.sid);
            e.setAttribute("client", r.client);
            e.setAttribute("project", r.projectName);
            e.setAttribute("query", r.queryName);
            e.setAttribute("status", r.status());
            e.setAttribute("rows", Integer.toString(r.rows.size()));
            if (r.ok() && r.maxRows > 0) e.setAttribute("maxRows", Integer.toString(r.maxRows));
            if (r.truncated) {
                e.setAttribute("truncated", "true");
                e.setAttribute("truncation", r.truncationCertain ? "certain" : "possible");
            }
            if (!r.totalRows.isEmpty()) e.setAttribute("totalRows", r.totalRows);
            e.setAttribute("durationMs", Long.toString(r.durationMs));
            root.appendChild(e);

            if (!r.params.isEmpty()) {
                Element ps = doc.createElement("parameters");
                for (Map.Entry<String, String> p : r.params.entrySet()) {
                    Element pe = doc.createElement("param");
                    pe.setAttribute("name", p.getKey());
                    pe.setTextContent(p.getValue());
                    ps.appendChild(pe);
                }
                e.appendChild(ps);
            }
            Element sql = doc.createElement("sql");
            sql.appendChild(doc.createCDATASection(r.sql.replace("]]>", "]] >")));
            e.appendChild(sql);

            if (!r.ok()) {
                Element err = doc.createElement("error");
                err.setTextContent(r.error);
                e.appendChild(err);
                continue;
            }
            String[] tags = new String[r.columns.size()];
            Element cols = doc.createElement("columns");
            for (int i = 0; i < tags.length; i++) {
                tags[i] = xmlName(r.columns.get(i));
                Element c = doc.createElement("column");
                c.setAttribute("name", r.columns.get(i));
                if (!r.columnTexts.get(i).isEmpty()) c.setAttribute("text", r.columnTexts.get(i));
                cols.appendChild(c);
            }
            e.appendChild(cols);
            Element rows = doc.createElement("rows");
            for (String[] row : r.rows) {
                Element re = doc.createElement("row");
                for (int i = 0; i < tags.length && i < row.length; i++) {
                    Element ce = doc.createElement(tags[i]);
                    ce.setTextContent(row[i]);
                    re.appendChild(ce);
                }
                rows.appendChild(re);
            }
            e.appendChild(rows);
        }
        return doc;
    }

    private static void transform(Document doc, Result out) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "1");
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        t.transform(new DOMSource(doc), out);
    }

    static String xmlName(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            sb.append(Character.isLetterOrDigit(ch) || ch == '_' || ch == '-' || ch == '.' ? ch : '_');
        }
        if (sb.length() == 0 || !(Character.isLetter(sb.charAt(0)) || sb.charAt(0) == '_')) sb.insert(0, '_');
        if (sb.toString().toLowerCase().startsWith("xml")) sb.insert(0, '_');
        return sb.toString();
    }

    static String safeFile(String s) {
        String r = s.replaceAll("[\\\\/:*?\"<>|]+", "_").replaceAll("\\s+", " ").trim();
        return r.length() > 120 ? r.substring(0, 120) : r;
    }
}
