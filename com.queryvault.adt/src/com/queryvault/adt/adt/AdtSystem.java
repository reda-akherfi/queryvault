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

    /** e.g. DEV/100 */
    public String label() {
        if (sid.isEmpty()) return projectName;
        return client.isEmpty() ? sid : sid + "/" + client;
    }

    @Override
    public String toString() { return label() + "  (" + projectName + ")"; }
}
