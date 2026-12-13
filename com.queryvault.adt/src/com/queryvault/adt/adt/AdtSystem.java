package com.queryvault.adt.adt;

/** An ABAP project in the workspace = one system/client/user logon. */
public final class AdtSystem {
    public final String projectName;
    public final String destinationId;
    public final String sid;
    public final String client;
    final Object abapProject;

    AdtSystem(String projectName, String destinationId, String sid, String client, Object abapProject) {
        this.projectName = projectName;
        this.destinationId = destinationId;
        this.sid = sid;
        this.client = client;
        this.abapProject = abapProject;
    }

    /**
     * True if a name from a quick batch means this system: DEV/100 (also DEV-100, DEV_100, DEV 100),
     * DEV (every client of DEV), the ABAP project name, or * / ALL.
     */
    public boolean matches(String token) {
        if (token == null) return false;
        String t = token.trim();
        if (t.equals("*") || t.equalsIgnoreCase("all")) return true;
        if (t.equalsIgnoreCase(label()) || t.equalsIgnoreCase(projectName)) return true;
        if (sid.isEmpty()) return false;
        String norm = t.replaceAll("[-_\\s]+", "/");
        if (!client.isEmpty() && norm.equalsIgnoreCase(sid + "/" + client)) return true;
        return t.equalsIgnoreCase(sid);
    }

    /** e.g. DEV/100 */
    public String label() {
        if (sid.isEmpty()) return projectName;
        return client.isEmpty() ? sid : sid + "/" + client;
    }

    @Override
    public String toString() { return label() + "  (" + projectName + ")"; }
}
