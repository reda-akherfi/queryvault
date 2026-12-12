package com.queryvault.adt.result;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Parses ADT's data-preview XML, which is column-oriented:
 * tableData / columns* / ( metadata@name, dataSet / data* ).
 * Matching is by local name, so namespace prefixes don't matter.
 */
public final class ResultParser {
    private ResultParser() {}

    public static void parseInto(byte[] xml, QueryResult r) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        Element root = doc.getDocumentElement();

        List<List<String>> data = new ArrayList<>();
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            String ln = local(n);
            if ("totalRows".equals(ln)) r.totalRows = n.getTextContent().trim();
            if (!"columns".equals(ln)) continue;

            String name = "COL" + (r.columns.size() + 1);
            String text = "";
            List<String> values = new ArrayList<>();
            for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
                if (!(c instanceof Element)) continue;
                if ("metadata".equals(local(c))) {
                    String nm = attr((Element) c, "name");
                    if (!nm.isEmpty()) name = nm;
                    text = attr((Element) c, "description");
                } else if ("dataSet".equals(local(c))) {
                    for (Node d = c.getFirstChild(); d != null; d = d.getNextSibling()) {
                        if (d instanceof Element && "data".equals(local(d))) values.add(d.getTextContent());
                    }
                }
            }
            r.columns.add(name);
            r.columnTexts.add(text);
            data.add(values);
        }

        int rowCount = 0;
        for (List<String> col : data) rowCount = Math.max(rowCount, col.size());
        for (int i = 0; i < rowCount; i++) {
            String[] row = new String[data.size()];
            for (int c = 0; c < data.size(); c++) {
                List<String> col = data.get(c);
                row[c] = i < col.size() ? col.get(i) : "";
            }
            r.rows.add(row);
        }
    }

    private static String local(Node n) {
        String ln = n.getLocalName();
        return ln != null ? ln : n.getNodeName().replaceFirst("^.*:", "");
    }

    private static String attr(Element e, String localName) {
        NamedNodeMap attrs = e.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Attr a = (Attr) attrs.item(i);
            String ln = a.getLocalName() != null ? a.getLocalName() : a.getName().replaceFirst("^.*:", "");
            if (localName.equals(ln)) return a.getValue();
        }
        return "";
    }
}
