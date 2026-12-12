package com.queryvault.adt.ui;

import java.io.File;
import java.util.Locale;

import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Display;

/** Small Windows conveniences: show a file in Explorer, put text on the clipboard. */
final class Desktop {
    private Desktop() {}

    static void reveal(File f) {
        try {
            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                if (f.isFile()) new ProcessBuilder("explorer.exe", "/select," + f.getAbsolutePath()).start();
                else new ProcessBuilder("explorer.exe", f.getAbsolutePath()).start();
                return;
            }
        } catch (Exception ignored) {
            // fall through
        }
        Program.launch((f.isFile() ? f.getParentFile() : f).getAbsolutePath());
    }

    static void copy(String text) {
        Clipboard cb = new Clipboard(Display.getCurrent());
        try {
            cb.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
        } finally {
            cb.dispose();
        }
    }
}
