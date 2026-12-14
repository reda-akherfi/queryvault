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
    /** True if the result is (or may be) incomplete because of the row limit. */
    public boolean truncated;
    /** True if SAP reported more matching rows than were returned (totalRows > rows), so truncation is certain. */
    public boolean truncationCertain;

    /**
     * Records one executed statement. SAP's totalRows is the full match count for a plain SELECT,
     * but only the returned count for some queries (e.g. DISTINCT), so:
     * total > returned  -> certainly cut off; returned == limit -> possibly cut off; otherwise complete.
     */
    public void noteStatement(int returned, String totalText, int limit) {
        long total = -1;
        try {
            total = Long.parseLong(totalText == null ? "" : totalText.trim());
        } catch (NumberFormatException e) {
            // unknown total
        }
        if (total > returned) {
            truncated = true;
            truncationCertain = true;
        } else if (limit > 0 && returned >= limit) {
            truncated = true;
        }
    }

    /** Human-readable explanation of the truncation, or "" if the result is complete. */
    public String truncationNote() {
        if (!truncated) return "";
        if (truncationCertain && !totalRows.isEmpty()) {
            return "Only " + rows.size() + " of " + totalRows + " rows returned (row limit " + maxRows
                    + "). Raise rows= to get them all.";
        }
        return "Row limit reached (" + maxRows + " rows): there may be more. Raise rows= and run again.";
    }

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
                return systemLabel + " · " + queryName + (truncationCertain && !totalRows.isEmpty()
                        ? "  (" + rows.size() + " of " + totalRows + ")" : "  (" + rows.size() + "+)");
            default:
                return systemLabel + " · " + queryName + "  (" + rows.size() + ")";
        }
    }
}
