package com.queryvault.adt.ui;

import java.io.File;

import com.queryvault.adt.code.CodeWriter;
import com.queryvault.adt.result.ResultWriter;

/** Finds the main file of a saved run: the query results, or the code if the run had no queries. */
final class RunFiles {
    private RunFiles() {}

    /** Main file of the most recent run on disk, or null. Works across Eclipse restarts. */
    static File latest(File root) {
        File best = null;
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return null;
        for (File d : dirs) {
            File f = main(d);
            if (f != null && (best == null || f.lastModified() > best.lastModified())) best = f;
        }
        return best;
    }

    private static File main(File folder) {
        for (String name : new String[] { ResultWriter.BUNDLE_NAME, CodeWriter.BUNDLE, "ALL_CODE_1.txt" }) {
            File f = new File(folder, name);
            if (f.isFile()) return f;
        }
        return null;
    }
}
