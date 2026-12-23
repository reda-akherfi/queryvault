package com.queryvault.adt.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.filesystem.EFS;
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
import org.eclipse.ui.ide.FileStoreEditorInput;
import org.eclipse.ui.part.ViewPart;

import com.queryvault.adt.code.CodeObject;
import com.queryvault.adt.code.CodeResult;
import com.queryvault.adt.code.CodeWriter;
import com.queryvault.adt.model.VaultFiles;
import com.queryvault.adt.result.QueryResult;
import com.queryvault.adt.result.ResultWriter;

/**
 * One tab per system × query, and one per system × block of source code. Every run is also saved to disk,
 * with one combined file to upload for the queries and one for the code.
 */
public class ResultsView extends ViewPart {
    public static final String ID = "com.queryvault.adt.views.results";

    private Label status;
    private CTabFolder tabs;
    private final List<Button> fileButtons = new ArrayList<>();
    private Button xmlButton;
    private List<QueryResult> results = new ArrayList<>();
    private List<CodeResult> code = new ArrayList<>();
    private File bundle;
    private File codeFile;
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
                () -> Desktop.copy(Desktop.folderPath(mainFile()))));
        fileButtons.add(button(buttons, "Show in Explorer", "Opens the run folder with the file to upload selected",
                () -> Desktop.reveal(mainFile())));
        xmlButton = button(buttons, "Copy as XML", "All query results as XML text, to paste instead of uploading", () -> copy(true));
        fileButtons.add(xmlButton);
        fileButtons.add(button(buttons, "Copy as text", "Query results as compact tab-separated text, followed by the source code if there is any",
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
            Desktop.copy(xml ? ResultWriter.toXmlString(results) : asText());
            status.setText(status.getText().replaceAll("  ✓ copied.*$", "") + "  ✓ copied");
        } catch (Exception e) {
            MessageDialog.openError(getSite().getShell(), "Query Vault", e.toString());
        }
    }

    // ------------------------------------------------------------------ used by the keyboard commands

    /** The query results file, or the code file if the run had no queries; null while a run is not saved yet. */
    File mainFile() { return bundle != null ? bundle : codeFile; }

    boolean hasContent() { return !results.isEmpty() || !code.isEmpty(); }

    String contentSummary() {
        String s = results.isEmpty() ? "" : results.size() + " result(s)";
        return code.isEmpty() ? s : (s.isEmpty() ? "" : s + " and ") + "the source code";
    }

    String asText() {
        String s = results.isEmpty() ? "" : ResultWriter.toText(results);
        return code.isEmpty() ? s : s + CodeWriter.toText(code, codeFile == null ? "" : codeFile.getParentFile().getName());
    }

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
        code = new ArrayList<>();
        bundle = null;
        codeFile = null;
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
        status.setText("Running " + (results.size() + code.size()) + " / " + expected + " …");
    }

    void addCode(long id, CodeResult r) {
        if (id != runId || tabs.isDisposed()) return;
        code.add(r);
        CTabItem item = new CTabItem(tabs, SWT.NONE);
        item.setText(r.title());
        item.setImage(look.icon(r));
        item.setForeground(look.color(r.status()));
        item.setToolTipText(r.summary() + (r.projectName.isEmpty() ? "" : "\n" + r.projectName));
        item.setControl(r.error == null ? codeTable(r) : text(r.error));
        if (tabs.getSelection() == null) tabs.setSelection(item);
        status.setText("Running " + (results.size() + code.size()) + " / " + expected + " …");
    }

    /** Reading many objects takes a while, so the status line shows where it is. */
    void codeProgress(long id, String system, int current, int total, String object) {
        if (id != runId || status.isDisposed()) return;
        status.setText("Running " + (results.size() + code.size()) + " / " + expected + " …  reading code on " + system
                + ": " + current + " / " + total + "  " + object);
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

    /** End of a run that contained source code, with or without queries. */
    void endRunWithCode(long id, List<QueryResult> orderedResults, File resultsFile, List<CodeResult> orderedCode, File combined,
            String error, boolean copyPath) {
        if (id != runId || status.isDisposed()) return;
        results = orderedResults;
        bundle = resultsFile;
        code = orderedCode;
        codeFile = combined;
        long objects = code.stream().mapToLong(CodeResult::read).sum();
        long problems = code.stream().mapToLong(r -> r.error != null ? 1 : r.problems()).sum();
        long leftOut = code.stream().mapToLong(r -> r.leftOut.size()).sum();
        long failed = results.stream().filter(r -> "error".equals(r.status())).count();
        long skipped = results.stream().filter(QueryResult::skipped).count();
        long truncated = results.stream().filter(r -> r.truncated).count();
        String done = "Done: ";
        if (!results.isEmpty()) {
            done += results.size() + " result(s)" + (failed > 0 ? ", " + failed + " failed" : "")
                    + (skipped > 0 ? ", " + skipped + " skipped" : "")
                    + (truncated > 0 ? ", " + truncated + " hit the row limit" : "") + "; ";
        }
        done += objects + " object(s) with source code" + (problems > 0 ? ", " + problems + " problem(s)" : "")
                + (leftOut > 0 ? ", " + leftOut + " left out by max=" : "") + ".";
        if (mainFile() == null) {
            status.setText(done + "  Saving failed: " + error);
            return;
        }
        done += "  Saved to " + mainFile().getParentFile().getName();
        if (error != null) done += "  (a file could not be saved: " + error + ")";
        if (copyPath) {
            Desktop.copy(Desktop.folderPath(mainFile()));
            done += "  ✓ folder path copied: paste it into the upload dialog";
        }
        status.setText(done);
        status.getParent().layout();
        setFileButtons(true);
        xmlButton.setEnabled(bundle != null);
    }

    // ------------------------------------------------------------------ tab contents

    private static final String[] CODE_COLUMNS = { "#", "Status", "Type", "Name", "Lines", "Package", "Author", "Remark" };
    private static final int[] CODE_WIDTHS = { 45, 90, 60, 300, 70, 180, 120, 600 };

    /** The objects of one code block; a double-click opens the saved source. */
    private Composite codeTable(CodeResult r) {
        Composite c = new Composite(tabs, SWT.NONE);
        GridLayout gl = new GridLayout(1, false);
        gl.marginWidth = 0;
        gl.marginHeight = 0;
        c.setLayout(gl);
        List<String> warnings = new ArrayList<>();
        if (!r.leftOut.isEmpty()) {
            warnings.add("⚠ " + r.leftOut.size() + " more objects were left out (max=" + r.max + "). Raise max= to get them all.");
        }
        for (String n : r.notes) warnings.add("ℹ " + n);
        for (String w : warnings) {
            Label l = new Label(c, SWT.WRAP);
            l.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
            l.setForeground(look.color("truncated"));
            l.setText(w);
        }
        Label info = new Label(c, SWT.NONE);
        info.setText(r.summary() + "  ·  " + r.durationMs + " ms  ·  double-click opens the source");
        if (!r.withoutSource.isEmpty()) info.setToolTipText("Without source code: " + String.join(", ", r.withoutSource));

        Table t = new Table(c, SWT.MULTI | SWT.FULL_SELECTION | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
        t.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        t.setHeaderVisible(true);
        t.setLinesVisible(true);
        for (int i = 0; i < CODE_COLUMNS.length; i++) {
            TableColumn col = new TableColumn(t, SWT.LEFT);
            col.setText(CODE_COLUMNS[i]);
            col.setWidth(CODE_WIDTHS[i]);
        }
        int n = 0;
        for (CodeObject o : r.objects) {
            TableItem item = new TableItem(t, SWT.NONE);
            item.setText(new String[] { String.valueOf(++n), o.status(), o.typeName(), o.name,
                    o.hasSource() ? String.valueOf(o.lines()) : "", o.packageName, o.author, o.remark() });
            item.setImage(1, look.icon(Look.state(o.status())));
            item.setForeground(look.color(Look.state(o.status())));
            item.setData(o);
        }
        t.addListener(SWT.DefaultSelection, e -> open(r, (CodeObject) e.item.getData())); // double-click or Enter
        t.addListener(SWT.KeyDown, e -> {
            if ((e.stateMask & SWT.MOD1) != 0 && (e.keyCode == 'c' || e.keyCode == 'C')) {
                StringBuilder sb = new StringBuilder(String.join("\t", CODE_COLUMNS)).append('\n');
                for (TableItem i : t.getSelection()) {
                    for (int k = 0; k < CODE_COLUMNS.length; k++) sb.append(k > 0 ? "\t" : "").append(i.getText(k));
                    sb.append('\n');
                }
                Desktop.copy(sb.toString());
            } else if ((e.stateMask & SWT.MOD1) != 0 && (e.keyCode == 'a' || e.keyCode == 'A')) {
                t.selectAll();
            }
        });
        return c;
    }

    private void open(CodeResult r, CodeObject o) {
        if (o == null || r.folder == null || o.file.isEmpty()) return;
        File f = new File(r.folder, o.file);
        try {
            // the plain text editor on purpose: ADT's own editors expect objects from a system, not files
            getSite().getPage().openEditor(new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(f)),
                    "org.eclipse.ui.DefaultTextEditor");
        } catch (Exception e) {
            Desktop.reveal(f);
        }
    }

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
            warn.setText("⚠ " + r.truncationNote());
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
        return text(r.error + "\n\n--- SQL sent ---\n" + r.sql);
    }

    private Text text(String content) {
        Text t = new Text(tabs, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
        t.setFont(JFaceResources.getTextFont());
        t.setText(content);
        return t;
    }

    @Override
    public void setFocus() { tabs.setFocus(); }
}
