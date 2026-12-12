package com.queryvault.adt.model;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

/** Last parameter values and the systems that were ticked, kept between Eclipse sessions. */
public final class StateStore {
    private static final Properties PROPS = new Properties();
    private static boolean loaded;

    private StateStore() {}

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        File f = VaultFiles.state();
        if (!f.exists()) return;
        try (InputStream in = new FileInputStream(f)) {
            PROPS.load(in);
        } catch (Exception ignored) {
            // a broken state file only costs remembered values
        }
    }

    private static synchronized void save() {
        try (OutputStream out = new FileOutputStream(VaultFiles.state())) {
            PROPS.store(out, "Query Vault state");
        } catch (Exception ignored) {
        }
    }

    public static synchronized String lastParam(String name) {
        load();
        return PROPS.getProperty("param." + name, "");
    }

    public static synchronized void rememberParam(String name, String value) {
        load();
        PROPS.setProperty("param." + name, value == null ? "" : value);
        save();
    }

    public static synchronized Set<String> selectedSystems() {
        load();
        String s = PROPS.getProperty("systems", "");
        Set<String> out = new LinkedHashSet<>();
        if (!s.isBlank()) out.addAll(Arrays.asList(s.split("\\|")));
        return out;
    }

    public static synchronized void rememberSystems(Set<String> projectNames) {
        load();
        PROPS.setProperty("systems", String.join("|", projectNames));
        save();
    }
}
