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

    public boolean ok() { return error == null; }

    public String title() {
        return systemLabel + " · " + queryName + (ok() ? "  (" + rows.size() + ")" : "  (error)");
    }
}
