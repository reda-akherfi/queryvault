package com.queryvault.adt.ui;

import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;

import com.queryvault.adt.code.CodeResult;
import com.queryvault.adt.result.QueryResult;

/**
 * Icons and colours for result states. Freed automatically when the owning control is disposed.
 * Colours are picked for the current theme (lighter shades on a dark background).
 */
final class Look {
    private final LocalResourceManager res;
    private final boolean dark;

    Look(Control owner) {
        res = new LocalResourceManager(JFaceResources.getResources(), owner);
        RGB bg = owner.getBackground().getRGB();
        dark = (bg.red * 299 + bg.green * 587 + bg.blue * 114) / 1000 < 128;
    }

    /** status: ok, truncated, error, skipped */
    Image icon(String status) {
        return image("tab_" + ("truncated".equals(status) || "error".equals(status) || "skipped".equals(status) ? status : "ok"));
    }

    /** Code tabs have their own icon while everything is fine; problems look the same as for queries. */
    Image icon(CodeResult r) {
        return "ok".equals(r.status()) ? image("tab_code") : icon(r.status());
    }

    /** Icon and colour state of one object: ok, error (also for partly read objects) or skipped. */
    static String state(String objectStatus) {
        return "partial".equals(objectStatus) ? "error" : objectStatus;
    }

    Image image(String name) {
        return res.create(ImageDescriptor.createFromFile(Look.class, "/icons/" + name + ".png"));
    }

    /** Tab text colour; null keeps the theme's normal colour. */
    Color color(String status) {
        switch (status) {
            case "truncated":
                return rgb(dark ? new RGB(0x6C, 0xAE, 0xFF) : new RGB(0x1E, 0x66, 0xC8));
            case "error":
                return rgb(dark ? new RGB(0xFF, 0x6B, 0x6B) : new RGB(0xC6, 0x28, 0x28));
            case "skipped":
                return rgb(dark ? new RGB(0x9A, 0xA0, 0xA8) : new RGB(0x80, 0x86, 0x8E));
            default:
                return null;
        }
    }

    String tooltip(QueryResult r) {
        switch (r.status()) {
            case "truncated":
                return r.truncationNote();
            case "error":
                return "Error: " + firstLine(r.error);
            case "skipped":
                return firstLine(r.error);
            default:
                return r.rows.size() + " rows";
        }
    }

    private Color rgb(RGB rgb) {
        return res.createColor(rgb);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }
}
