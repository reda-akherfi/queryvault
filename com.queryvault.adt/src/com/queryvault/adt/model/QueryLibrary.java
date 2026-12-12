package com.queryvault.adt.model;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Reads and writes %USERPROFILE%\QueryVault\queries.xml. The file is plain XML: edit, copy or version it freely. */
public final class QueryLibrary {

    private final File file;
    private final List<SavedQuery> queries = new ArrayList<>();
    private long loadedStamp = -1;

    public QueryLibrary(File file) { this.file = file; }

    public File file() { return file; }

    public List<SavedQuery> queries() { return queries; }

    /** Reloads if the file was changed outside Eclipse. Returns true if it reloaded. */
    public boolean reloadIfChanged() throws Exception {
        if (file.exists() && file.lastModified() != loadedStamp) {
            load();
            return true;
        }
        return false;
    }

    public void load() throws Exception {
        queries.clear();
        if (!file.exists()) {
            queries.addAll(StarterQueries.create());
            save();
            return;
        }
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document doc = f.newDocumentBuilder().parse(file);
        NodeList list = doc.getDocumentElement().getElementsByTagName("query");
        for (int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);
            SavedQuery q = new SavedQuery();
            if (!e.getAttribute("id").isEmpty()) q.id = e.getAttribute("id");
            q.name = e.getAttribute("name");
            q.tags = e.getAttribute("tags");
            try {
                q.maxRows = Integer.parseInt(e.getAttribute("maxRows"));
            } catch (NumberFormatException ex) {
                q.maxRows = 500;
            }
            q.description = childText(e, "description");
            q.sql = childText(e, "sql");
            queries.add(q);
        }
        loadedStamp = file.lastModified();
    }

    public void save() throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = doc.createElement("queryLibrary");
        root.setAttribute("version", "1");
        doc.appendChild(root);
        for (SavedQuery q : queries) {
            Element e = doc.createElement("query");
            e.setAttribute("id", q.id);
            e.setAttribute("name", q.name);
            e.setAttribute("tags", q.tags);
            e.setAttribute("maxRows", Integer.toString(q.maxRows));
            Element d = doc.createElement("description");
            d.appendChild(doc.createTextNode(q.description));
            e.appendChild(d);
            Element s = doc.createElement("sql");
            s.appendChild(q.sql.contains("]]>") ? doc.createTextNode(q.sql) : doc.createCDATASection(q.sql));
            e.appendChild(s);
            root.appendChild(e);
        }
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        t.transform(new DOMSource(doc), new StreamResult(tmp));
        if (file.exists() && !file.delete()) throw new IllegalStateException("Cannot replace " + file);
        if (!tmp.renameTo(file)) throw new IllegalStateException("Cannot write " + file);
        loadedStamp = file.lastModified();
    }

    private static String childText(Element e, String tag) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && tag.equals(n.getNodeName())) return n.getTextContent();
        }
        return "";
    }
}
