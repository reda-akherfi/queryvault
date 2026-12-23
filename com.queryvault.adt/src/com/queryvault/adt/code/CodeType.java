package com.queryvault.adt.code;

import java.util.Locale;

/** The object types whose source code can be extracted, with their file extension (abapGit style). */
public enum CodeType {
    CLAS("clas.abap", "CLASS"),
    INTF("intf.abap", "INTERFACE"),
    PROG("prog.abap", "PROGRAM", "REPORT", "REPO"),
    INCL("incl.abap", "INCLUDE"),
    FUGR("fugr.abap", "FUNCTIONGROUP", "FG"),
    FUNC("func.abap", "FUNCTION", "FM"),
    DDLS("ddls.asddls", "CDS", "DDL"),
    DCLS("dcls.asdcls", "DCL"),
    DDLX("ddlx.asddlxs"),
    BDEF("bdef.asbdef"),
    SRVD("srvd.srvdsrv"),
    TABL("tabl.txt", "TABLE", "STRUCTURE", "STRU"),
    ENHO("enho.abap", "ENHANCEMENT");

    public final String extension;
    private final String[] aliases;

    CodeType(String extension, String... aliases) {
        this.extension = extension;
        this.aliases = aliases;
    }

    /** The R3TR object type in TADIR, or null if the type has no TADIR entry of its own (function modules). */
    public String tadirType() {
        if (this == FUNC) return null;
        return this == INCL ? "PROG" : name();
    }

    /** Comment prefix used for the separators between the parts of an individual file. */
    String comment() {
        switch (this) {
            case CLAS:
            case INTF:
            case PROG:
            case INCL:
            case FUGR:
            case FUNC:
            case ENHO:
                return "*";
            default:
                return "//";
        }
    }

    /** Type for a word in a batch (CLAS, class, CDS ...), or null. */
    public static CodeType of(String word) {
        String w = word == null ? "" : word.trim().toUpperCase(Locale.ROOT);
        for (CodeType t : values()) {
            if (t.name().equals(w)) return t;
            for (String a : t.aliases) {
                if (a.equals(w)) return t;
            }
        }
        return null;
    }

    public static String names() {
        StringBuilder sb = new StringBuilder();
        for (CodeType t : values()) sb.append(sb.length() > 0 ? ", " : "").append(t.name());
        return sb.toString();
    }
}
