package com.queryvault.adt.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.part.ViewPart;

import com.queryvault.adt.model.VaultFiles;
import com.queryvault.adt.result.QueryResult;
import com.queryvault.adt.result.ResultWriter;

/** One tab per system × query. Every run is also saved to disk as XML, with one combined file to upload. */
public class ResultsView extends ViewPart {
    public static final String ID = "com.queryvault.adt.views.results";

    private Label status;
    private CTabFolder tabs;
    private final List<Button> fileButtons = new ArrayList<>();
    private List<QueryResult> results = new ArrayList<>();
    private File bundle;
    private long runId;
    private int expected;
    private Look look;

    @Override
    public void createPartControl(Composite parent) {
        look = new Look(parent);
        parent.setLayout(new GridLayout(1, false));
        Composite top = new Composite(parent, SWT.NONE);
        top.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        GridLayout tl = new GridLayout(2, false);
        tl.marginWidth = 0;
        tl.marginHeight = 0;
        top.setLayout(tl);
        status = new Label(top, SWT.NONE);
        status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        status.setText("Run queries from the Query Vault view.");

        Composite buttons = new Composite(top, SWT.NONE);
        buttons.setLayout(new RowLayout(SWT.HORIZONTAL));
        fileButtons.add(button(buttons, "Copy folder path", "Copies the run folder. Paste it into the upload dialog's address or file name box to open the folder there",
                () -> Desktop.copy(Desktop.folderPath(bundle))));
        fileButtons.add(button(buttons, "Show in Explorer", "Opens the run folder with ALL_RESULTS.xml selected",
                () -> Desktop.reveal(bundle)));
        fileButtons.add(button(buttons, "Copy as XML", "Whole run as XML text, to paste instead of uploading",
                () -> copy(true)));
        fileButtons.add(button(buttons, "Copy as text", "Compact tab-separated text (smallest to paste)",
                () -> copy(false)));
        button(buttons, "All runs", "Open the results folder", () -> Desktop.reveal(VaultFiles.resultsRoot()));
        setFileButtons(false);

        tabs = new CTabFolder(parent, SWT.BORDER | SWT.CLOSE);
        tabs.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
    }

    private static Button button(Composite parent, String text, String tip, Runnable r) {
        Button b = new Button(parent, SWT.PUSH);
        b.setText(text);
        b.setToolTipText(tip);
        b.addListener(SWT.Selection, e -> r.run());
        return b;
    }

    private void setFileButtons(boolean enabled) {
        for (Button b : fileButtons) b.setEnabled(enabled);
    }

    private void copy(boolean xml) {
        try {
            Desktop.copy(xml ? ResultWriter.toXmlString(results) : ResultWriter.toText(results));
            status.setText(status.getText().replaceAll("  ✓ copied.*$", "") + "  ✓ copied");
        } catch (Exception e) {
            MessageDialog.openError(getSite().getShell(), "Query Vault", e.toString());
        }
    }

    // ------------------------------------------------------------------ used by the keyboard commands

    File bundle() { return bundle; }

    List<QueryResult> results() { return results; }

    void showMessage(String text) {
        if (!status.isDisposed()) {
            status.setText(text);
            status.getParent().layout();
        }
    }

    // ------------------------------------------------------------------ run lifecycle (UI thread)

    long beginRun(int expectedResults) {
        runId++;
        expected = expectedResults;
        results = new ArrayList<>();
        bundle = null;
        for (CTabItem i : tabs.getItems()) i.dispose();
        setFileButtons(false);
        status.setText("Running 0 / " + expected + " …");
        return runId;
    }

    void addResult(long id, QueryResult r) {
        if (id != runId || tabs.isDisposed()) return;
        results.add(r);
        CTabItem item = new CTabItem(tabs, SWT.NONE);
        item.setText(r.title());
        item.setImage(look.icon(r.status()));
        item.setForeground(look.color(r.status())); // blue = row limit reached, red = error, grey = skipped
        item.setToolTipText(look.tooltip(r) + (r.projectName.isEmpty() ? "" : "\n" + r.projectName)
                + (r.params.isEmpty() ? "" : "\n" + r.params));
        item.setControl(r.ok() ? table(r) : errorText(r));
        if (tabs.getSelection() == null || !r.ok() && results.size() == 1) tabs.setSelection(item);
        status.setText("Running " + results.size() + " / " + expected + " …");
    }

    void endRun(long id, List<QueryResult> ordered, File bundleFile, String error) {
        endRun(id, ordered, bundleFile, error, false);
    }

    /** {@code copyPath}: quick runs put the results file path on the clipboard, ready to paste into an upload box. */
    void endRun(long id, List<QueryResult> ordered, File bundleFile, String error, boolean copyPath) {
        if (id != runId || status.isDisposed()) return;
        results = ordered;
        bundle = bundleFile;
        long failed = ordered.stream().filter(r -> "error".equals(r.status())).count();
        long skipped = ordered.stream().filter(QueryResult::skipped).count();
        long truncated = ordered.stream().filter(r -> r.truncated).count();
        if (error != null) {
            status.setText("Done, but saving failed: " + error);
            return;
        }
        String done = "Done: " + ordered.size() + " result(s)" + (failed > 0 ? ", " + failed + " failed" : "")
                + (skipped > 0 ? ", " + skipped + " skipped" : "")
                + (truncated > 0 ? ", " + truncated + " hit the row limit" : "")
                + ".  Saved to " + bundle.getParentFile().getName() + "\\" + bundle.getName();
        if (copyPath) {
            Desktop.copy(Desktop.folderPath(bundle));
            done += "  ✓ folder path copied: paste it into the upload dialog";
        }
        status.setText(done);
        status.getParent().layout();
        setFileButtons(true);
    }

    // ------------------------------------------------------------------ tab contents

    private Composite table(QueryResult r) {
        Composite c = new Composite(tabs, SWT.NONE);
        GridLayout gl = new GridLayout(1, false);
        gl.marginWidth = 0;
        gl.marginHeight = 0;
        c.setLayout(gl);
        if (r.truncated) {
            Label warn = new Label(c, SWT.WRAP);
            warn.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
            warn.setForeground(look.color("truncated"));
            warn.setText("⚠ Row limit reached (" + r.maxRows + " rows): there may be more. Raise rows= (or Max rows) and run again.");
        }
        Label info = new Label(c, SWT.NONE);
        info.setText(r.rows.size() + " rows" + (r.totalRows.isEmpty() ? "" : " of " + r.totalRows) + "  ·  "
                + r.durationMs + " ms" + (r.params.isEmpty() ? "" : "  ·  " + r.params) + "  ·  Ctrl+C copies selected rows");

        Table t = new Table(c, SWT.VIRTUAL | SWT.MULTI | SWT.FULL_SELECTION | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
        t.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        t.setHeaderVisible(true);
        t.setLinesVisible(true);
        GC gc = new GC(t);
        try {
            for (int i = 0; i < r.columns.size(); i++) {
                TableColumn col = new TableColumn(t, SWT.LEFT);
                col.setText(r.columns.get(i));
                col.setToolTipText(r.columnTexts.get(i));
                int w = gc.textExtent(r.columns.get(i)).x;
                for (int k = 0; k < Math.min(200, r.rows.size()); k++) {
                    String v = r.rows.get(k)[i];
                    if (v != null) w = Math.max(w, gc.textExtent(v).x);
                }
                col.setWidth(Math.min(400, w + 24));
            }
        } finally {
            gc.dispose();
        }
        t.addListener(SWT.SetData, e -> {
            TableItem item = (TableItem) e.item;
            String[] row = r.rows.get(t.indexOf(item));
            for (int i = 0; i < row.length; i++) item.setText(i, row[i] == null ? "" : row[i]);
        });
        t.setItemCount(r.rows.size());
        t.addListener(SWT.KeyDown, e -> {
            if ((e.stateMask & SWT.MOD1) != 0 && (e.keyCode == 'c' || e.keyCode == 'C')) {
                StringBuilder sb = new StringBuilder(String.join("\t", r.columns)).append('\n');
                for (int idx : t.getSelectionIndices()) sb.append(String.join("\t", r.rows.get(idx))).append('\n');
                Desktop.copy(sb.toString());
            } else if ((e.stateMask & SWT.MOD1) != 0 && (e.keyCode == 'a' || e.keyCode == 'A')) {
                t.selectAll();
            }
        });
        return c;
    }

    private Text errorText(QueryResult r) {
        Text t = new Text(tabs, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
        t.setFont(JFaceResources.getTextFont());
        t.setText(r.error + "\n\n--- SQL sent ---\n" + r.sql);
        return t;
    }

    @Override
    public void setFocus() { tabs.setFocus(); }
}
