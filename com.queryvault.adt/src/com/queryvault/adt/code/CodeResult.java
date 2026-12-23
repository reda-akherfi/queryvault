package com.queryvault.adt.code;

import java.util.ArrayList;
import java.util.List;

/** One "#qv code" block run against one system. */
public final class CodeResult {
    public int order;
    public String blockName = "";
    public String systemLabel = "";
    public String sid = "";
    public String client = "";
    public String projectName = "";

    public final List<CodeObject> objects = new ArrayList<>();
    /** Objects found in a transport or package that have no source code, as "TYPE NAME". */
    public final List<String> withoutSource = new ArrayList<>();
    /** Objects left out because of max=, as "TYPE NAME". */
    public final List<String> leftOut = new ArrayList<>();
    public final List<String> notes = new ArrayList<>();
    public int max;
    public long durationMs;
    /** Folder of the run; {@link CodeObject#file} is relative to it. Null until the individual files are written. */
    public java.io.File folder;
    /** Set if the whole block failed, e.g. because the system isn't open. */
    public String error;

    public int read() {
        int n = 0;
        for (CodeObject o : objects) if (o.hasSource()) n++;
        return n;
    }

    public long problems() {
        return objects.stream().filter(o -> !"ok".equals(o.status())).count();
    }

    /** error (red), truncated (blue) or ok: the same states as query tabs. */
    public String status() {
        if (error != null) return "error";
        if (problems() > 0) return "error";
        return leftOut.isEmpty() ? "ok" : "truncated";
    }

    public String title() {
        String t = systemLabel + " · " + blockName;
        if (error != null) return t + "  (error)";
        int wanted = objects.size() + leftOut.size();
        return t + "  (" + (read() == wanted ? "" + read() : read() + " of " + wanted) + ")";
    }

    public String summary() {
        if (error != null) return "Error: " + error;
        StringBuilder sb = new StringBuilder();
        sb.append(read()).append(read() == 1 ? " object read" : " objects read");
        if (problems() > 0) sb.append(", ").append(problems()).append(" with problems");
        if (!leftOut.isEmpty()) sb.append(", ").append(leftOut.size()).append(" left out (max=").append(max).append(")");
        if (!withoutSource.isEmpty()) sb.append(", ").append(withoutSource.size()).append(" without source code");
        return sb.toString();
    }
}
