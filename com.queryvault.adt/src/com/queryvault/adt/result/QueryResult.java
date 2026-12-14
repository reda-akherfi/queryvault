package com.queryvault.adt.result;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One query run against one system. */
public class QueryResult {
    public String systemLabel = "";
    public String sid = "";
    public String client = "";
    public String projectName = "";
    public String queryName = "";
    public String sql = "";
    public final Map<String, String> params = new LinkedHashMap<>();

    public final List<String> columns = new ArrayList<>();
    public final List<String> columnTexts = new ArrayList<>();
    public final List<String[]> rows = new ArrayList<>();
    public String totalRows = "";
    public long durationMs;
    public String error;
    /** Position in the run (system x query order), used to sort the saved bundle. */
    public int order;
    /** The row limit the query ran with. */
    public int maxRows;
    /** True if a statement returned as many rows as the limit: more rows may exist. */
    public boolean truncated;

    public boolean skipped() { return error != null && error.startsWith("Skipped:"); }

    /** ok, truncated, error or skipped: also written to the XML. */
    public String status() {
        if (skipped()) return "skipped";
        if (!ok()) return "error";
        return truncated ? "truncated" : "ok";
    }

    public boolean ok() { return error == null; }

    public String title() {
        switch (status()) {
            case "skipped":
                return systemLabel + " · " + queryName + "  (skipped)";
            case "error":
                return systemLabel + " · " + queryName + "  (error)";
            case "truncated":
                return systemLabel + " · " + queryName + "  (" + rows.size() + "+)";
            default:
                return systemLabel + " · " + queryName + "  (" + rows.size() + ")";
        }
    }
}
