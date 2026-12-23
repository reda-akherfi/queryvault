package com.queryvault.adt.code;

import java.util.ArrayList;
import java.util.List;

/** One repository object on one system: what was asked for, where it lives, and its source. */
public final class CodeObject {

    /** A separately numbered piece of source, e.g. the global class or a function group include. */
    public static final class Part {
        /** Short title; names the Eclipse editor tab where there is one. */
        public final String title;
        public final String source;

        public Part(String title, String source) {
            this.title = title;
            this.source = source;
        }

        public int lines() { return source.isEmpty() ? 0 : source.split("\n", -1).length; }
    }

    /** null only for a line of the batch that could not be turned into an object. */
    public CodeType type;
    public String name = "";
    public boolean tests;
    public boolean inactive;

    public String packageName = "";
    public String author = "";
    /** Function group of a function module. */
    public String group = "";
    /** DD02L class of a TABL (TRANSP, INTTAB ...), if known. */
    public String tableClass = "";

    public final List<Part> parts = new ArrayList<>();
    /** Set if nothing could be read. */
    public String error;
    /** Problems with single parts; the rest of the object is still there. */
    public final List<String> partErrors = new ArrayList<>();
    /** Neutral remarks, e.g. "name found through its CDS entity". */
    public final List<String> notes = new ArrayList<>();
    /** Path of the individual file relative to the run folder. */
    public String file = "";

    public static CodeObject of(CodeType type, String name, boolean tests, boolean inactive) {
        CodeObject o = new CodeObject();
        o.type = type;
        o.name = name;
        o.tests = tests;
        o.inactive = inactive;
        return o;
    }

    /** A line of the batch that produced nothing, kept so the index shows it. */
    public static CodeObject failedLine(String line, String error) {
        CodeObject o = new CodeObject();
        o.name = line;
        o.error = error;
        return o;
    }

    public String typeName() { return type == null ? "-" : type.name(); }

    /** ok, partial (some parts missing), error or skipped */
    public String status() {
        if (error != null) return error.startsWith("Skipped:") ? "skipped" : "error";
        return partErrors.isEmpty() ? "ok" : "partial";
    }

    public boolean hasSource() { return error == null && !parts.isEmpty(); }

    public int lines() {
        int n = 0;
        for (Part p : parts) n += p.lines();
        return n;
    }

    /** Everything worth telling about this object, on one line. */
    public String remark() {
        List<String> all = new ArrayList<>();
        if (error != null) all.add(error);
        all.addAll(partErrors);
        all.addAll(notes);
        return String.join("; ", all).replaceAll("\\s*\\n\\s*", " ");
    }

    String key() { return typeName() + " " + name + (inactive ? " inactive" : ""); }

    /** Text used to compare two copies of an object. */
    String fingerprint() {
        StringBuilder sb = new StringBuilder();
        for (Part p : parts) sb.append(p.title).append('\u0000').append(p.source).append('\u0001');
        return sb.toString();
    }
}
