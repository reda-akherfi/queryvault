package com.queryvault.adt.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.Viewer;
import org.eclipse.jface.viewers.ViewerComparator;
import org.eclipse.jface.viewers.ViewerFilter;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.part.ViewPart;

import com.queryvault.adt.adt.AdtBridge;
import com.queryvault.adt.adt.AdtSystem;
import com.queryvault.adt.model.Params;
import com.queryvault.adt.model.QueryLibrary;
import com.queryvault.adt.model.SavedQuery;
import com.queryvault.adt.model.StateStore;
import com.queryvault.adt.model.VaultFiles;

/** Searchable list of saved queries plus the systems to run them on. */
public class QueryVaultView extends ViewPart {
    public static final String ID = "com.queryvault.adt.views.library";

    private final QueryLibrary library = new QueryLibrary(VaultFiles.library());
    private Text search;
    private Composite systemsBox;
    private TableViewer viewer;
    private Text preview;
    private List<AdtSystem> systems = new ArrayList<>();
    private final List<Button> systemChecks = new ArrayList<>();
    private String systemsKey = "";

    @Override
    public void createPartControl(Composite parent) {
        parent.setLayout(new GridLayout(1, false));

        search = new Text(parent, SWT.SEARCH | SWT.ICON_SEARCH | SWT.ICON_CANCEL);
        search.setMessage("Search name, tags, description or SQL…   (Enter = run, ↓ = list)");
        search.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        search.addModifyListener(e -> {
            viewer.refresh();
            selectFirstIfNone();
        });
        search.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == SWT.ARROW_DOWN) {
                    viewer.getTable().setFocus();
                    selectFirstIfNone();
                    e.doit = false;
                } else if (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) {
                    selectFirstIfNone();
                    runSelected();
                    e.doit = false;
                }
            }
        });

        Composite sysRow = new Composite(parent, SWT.NONE);
        sysRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        GridLayout sl = new GridLayout(3, false);
        sl.marginWidth = 0;
        sl.marginHeight = 0;
        sysRow.setLayout(sl);
        new Label(sysRow, SWT.NONE).setText("Run on:");
        systemsBox = new Composite(sysRow, SWT.NONE);
        systemsBox.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        RowLayout rl = new RowLayout(SWT.HORIZONTAL);
        rl.wrap = true;
        rl.marginTop = 0;
        rl.marginBottom = 0;
        systemsBox.setLayout(rl);
        Button refresh = new Button(sysRow, SWT.PUSH);
        refresh.setText("Refresh systems");
        refresh.addListener(SWT.Selection, e -> refreshSystems(true));

        SashForm sash = new SashForm(parent, SWT.VERTICAL);
        sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        createTable(sash);
        preview = new Text(sash, SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL | SWT.BORDER);
        preview.setFont(JFaceResources.getTextFont());
        sash.setWeights(new int[] { 62, 38 });

        Composite buttons = new Composite(parent, SWT.NONE);
        buttons.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        RowLayout bl = new RowLayout(SWT.HORIZONTAL);
        bl.marginLeft = 0;
        buttons.setLayout(bl);
        button(buttons, "⚡ Quick run (from clipboard)", this::quickRunFromClipboard);
        button(buttons, "Run selected", this::runSelected);
        button(buttons, "New…", this::newQuery);
        button(buttons, "Edit…", this::editSelected);
        button(buttons, "Duplicate", this::duplicateSelected);
        button(buttons, "Delete", this::deleteSelected);
        button(buttons, "Open vault folder", () -> Desktop.reveal(library.file()));
        button(buttons, "Reload", this::reload);

        Label keys = new Label(parent, SWT.NONE);
        keys.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        keys.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_DARK_GRAY));
        keys.setText("Ctrl+Alt+Q, then:  V quick run from clipboard · Q vault · R results · L run last again · "
                + "N new query · C copy results folder path · T copy as text · F results folder");

        reload();
        refreshSystems(true);
    }

    private void createTable(Composite parent) {
        viewer = new TableViewer(parent, SWT.MULTI | SWT.FULL_SELECTION | SWT.BORDER | SWT.V_SCROLL);
        Table t = viewer.getTable();
        t.setHeaderVisible(true);
        t.setLinesVisible(true);
        column("Name", 300, q -> q.name);
        column("Parameters", 150, q -> String.join(", ", Params.find(q.sql).keySet()));
        column("Tags", 180, q -> q.tags);
        column("Description", 500, q -> q.description.replace('\n', ' '));
        viewer.setContentProvider(ArrayContentProvider.getInstance());
        viewer.setComparator(new ViewerComparator() {
            @Override
            public int compare(Viewer v, Object a, Object b) {
                return ((SavedQuery) a).name.compareToIgnoreCase(((SavedQuery) b).name);
            }
        });
        viewer.addFilter(new ViewerFilter() {
            @Override
            public boolean select(Viewer v, Object parentElement, Object element) {
                return ((SavedQuery) element).matches(search.getText());
            }
        });
        viewer.addDoubleClickListener(e -> runSelected());
        viewer.addSelectionChangedListener(e -> updatePreview());
        t.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) runSelected();
                else if (e.keyCode == SWT.DEL) deleteSelected();
                else if (e.keyCode == SWT.F2) editSelected();
                else if (e.character == 'n' && (e.stateMask & SWT.MOD1) != 0) newQuery();
                else if (e.keyCode == SWT.ARROW_UP && t.getSelectionIndex() == 0) search.setFocus();
            }
        });
    }

    private interface Text1 {
        String get(SavedQuery q);
    }

    private void column(String title, int width, Text1 f) {
        TableViewerColumn c = new TableViewerColumn(viewer, SWT.LEFT);
        c.getColumn().setText(title);
        c.getColumn().setWidth(width);
        c.setLabelProvider(new ColumnLabelProvider() {
            @Override
            public String getText(Object element) { return f.get((SavedQuery) element); }

            @Override
            public String getToolTipText(Object element) { return ((SavedQuery) element).description; }
        });
    }

    private static void button(Composite parent, String label, Runnable r) {
        Button b = new Button(parent, SWT.PUSH);
        b.setText(label);
        b.addListener(SWT.Selection, e -> r.run());
    }

    // ------------------------------------------------------------------ systems

    private void refreshSystems(boolean force) {
        List<AdtSystem> found = AdtBridge.discoverSystems();
        String key = found.stream().map(s -> s.projectName).collect(Collectors.joining("|"));
        if (!force && key.equals(systemsKey)) return;
        systemsKey = key;
        systems = found;
        for (Control c : systemsBox.getChildren()) c.dispose();
        systemChecks.clear();
        Set<String> remembered = StateStore.selectedSystems();
        if (systems.isEmpty()) {
            Label l = new Label(systemsBox, SWT.NONE);
            String err = AdtBridge.lastDiscoveryError();
            l.setText(err.isEmpty() ? "No open ABAP projects in this workspace." : err);
        }
        for (AdtSystem s : systems) {
            Button b = new Button(systemsBox, SWT.CHECK);
            b.setText(s.label());
            b.setToolTipText(s.projectName);
            b.setSelection(remembered.contains(s.projectName) || (remembered.isEmpty() && systems.size() == 1));
            b.setData(s);
            b.addListener(SWT.Selection, e -> rememberSystems());
            systemChecks.add(b);
        }
        systemsBox.getParent().getParent().layout(true, true);
    }

    private void rememberSystems() {
        Set<String> names = new LinkedHashSet<>();
        for (AdtSystem s : selectedSystems()) names.add(s.projectName);
        StateStore.rememberSystems(names);
    }

    private List<AdtSystem> selectedSystems() {
        List<AdtSystem> out = new ArrayList<>();
        for (Button b : systemChecks) {
            if (!b.isDisposed() && b.getSelection()) out.add((AdtSystem) b.getData());
        }
        return out;
    }

    // ------------------------------------------------------------------ actions

    private List<SavedQuery> selectedQueries() {
        List<SavedQuery> out = new ArrayList<>();
        for (Object o : ((IStructuredSelection) viewer.getSelection()).toList()) out.add((SavedQuery) o);
        return out;
    }

    private void selectFirstIfNone() {
        if (viewer.getSelection().isEmpty() && viewer.getTable().getItemCount() > 0) {
            viewer.setSelection(new StructuredSelection(viewer.getElementAt(0)), true);
        }
    }

    private void updatePreview() {
        List<SavedQuery> sel = selectedQueries();
        if (sel.isEmpty()) {
            preview.setText("");
        } else if (sel.size() == 1) {
            SavedQuery q = sel.get(0);
            preview.setText(q.description + "\n\n" + q.sql);
        } else {
            preview.setText(sel.size() + " queries selected. They run together; shared parameter names are asked once:\n\n"
                    + sel.stream().map(q -> "  • " + q.name).collect(Collectors.joining("\n")));
        }
    }

    /** Quick mode: run the batch on the clipboard (as copied from a chat). */
    void quickRunFromClipboard() {
        refreshSystems(false);
        RunCoordinator.runQuick(getSite().getShell(), getSite().getPage(), Desktop.clipboardText(),
                new ArrayList<>(systems), selectedSystems());
    }

    void runSelected() {
        List<SavedQuery> sel = selectedQueries();
        if (sel.isEmpty()) return;
        refreshSystems(false);
        RunCoordinator.run(getSite().getShell(), getSite().getPage(), sel, selectedSystems());
    }

    void newQuery() {
        SavedQuery q = new SavedQuery();
        QueryEditDialog d = new QueryEditDialog(getSite().getShell(), q, "New query");
        if (d.open() == Window.OK) {
            library.queries().add(q);
            saveAndShow(q);
        }
    }

    private void editSelected() {
        List<SavedQuery> sel = selectedQueries();
        if (sel.size() != 1) return;
        SavedQuery work = sel.get(0).copy();
        QueryEditDialog d = new QueryEditDialog(getSite().getShell(), work, "Edit query");
        if (d.open() == Window.OK) {
            SavedQuery q = sel.get(0);
            q.name = work.name;
            q.tags = work.tags;
            q.description = work.description;
            q.sql = work.sql;
            q.maxRows = work.maxRows;
            saveAndShow(q);
        }
    }

    private void duplicateSelected() {
        List<SavedQuery> sel = selectedQueries();
        if (sel.size() != 1) return;
        SavedQuery q = sel.get(0).copy();
        q.name = q.name + " (copy)";
        library.queries().add(q);
        saveAndShow(q);
        editSelected();
    }

    private void deleteSelected() {
        List<SavedQuery> sel = selectedQueries();
        if (sel.isEmpty()) return;
        String what = sel.size() == 1 ? "\"" + sel.get(0).name + "\"" : sel.size() + " queries";
        if (!MessageDialog.openQuestion(getSite().getShell(), "Delete", "Delete " + what + " from the vault?")) return;
        library.queries().removeAll(sel);
        saveAndShow(null);
    }

    private void saveAndShow(SavedQuery select) {
        try {
            library.save();
        } catch (Exception e) {
            MessageDialog.openError(getSite().getShell(), "Query Vault", "Could not save " + library.file() + ":\n" + e);
        }
        viewer.setInput(library.queries());
        if (select != null) viewer.setSelection(new StructuredSelection(select), true);
        updatePreview();
    }

    private void reload() {
        try {
            library.load();
        } catch (Exception e) {
            MessageDialog.openError(getSite().getShell(), "Query Vault",
                    "Could not read " + library.file() + ":\n" + e + "\n\nFix the XML or rename the file to start fresh.");
        }
        viewer.setInput(library.queries());
        updatePreview();
    }

    public void focusSearch() {
        search.setFocus();
        search.selectAll();
    }

    @Override
    public void setFocus() {
        try {
            if (library.reloadIfChanged()) viewer.setInput(library.queries());
        } catch (Exception ignored) {
            // keep what is shown; Reload reports the error
        }
        refreshSystems(false);
        search.setFocus();
    }
}
