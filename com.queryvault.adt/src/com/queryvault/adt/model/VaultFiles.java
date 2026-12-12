package com.queryvault.adt.model;

import java.io.File;

/** Everything lives in one Windows folder: %USERPROFILE%\QueryVault (override with -Dqueryvault.home=... in eclipse.ini). */
public final class VaultFiles {
    private VaultFiles() {}

    public static File home() {
        String override = System.getProperty("queryvault.home");
        File dir = override != null && !override.isBlank()
                ? new File(override)
                : new File(System.getProperty("user.home"), "QueryVault");
        dir.mkdirs();
        return dir;
    }

    public static File library() { return new File(home(), "queries.xml"); }

    public static File state() { return new File(home(), "state.properties"); }

    public static File resultsRoot() {
        File d = new File(home(), "results");
        d.mkdirs();
        return d;
    }
}
