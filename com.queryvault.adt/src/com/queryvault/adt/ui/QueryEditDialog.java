package com.queryvault.adt.ui;

import java.util.stream.Collectors;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.Text;

import com.queryvault.adt.model.Params;
import com.queryvault.adt.model.SavedQuery;

class QueryEditDialog extends Dialog {
    private final SavedQuery q;
    private final String title;
    private Text name;
    private Text tags;
    private Text description;
    private Text sql;
    private Spinner maxRows;
    private Label detected;

    QueryEditDialog(Shell parent, SavedQuery q, String title) {
        super(parent);
        this.q = q;
        this.title = title;
    }

    @Override
    protected void configureShell(Shell shell) {
        super.configureShell(shell);
        shell.setText(title);
    }

    @Override
    protected boolean isResizable() { return true; }

    @Override
    protected Point getInitialSize() { return new Point(900, 680); }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite c = (Composite) super.createDialogArea(parent);
        c.setLayout(new GridLayout(2, false));

        name = field(c, "Name:", q.name);
        tags = field(c, "Tags:", q.tags);
        tags.setMessage("space separated keywords, e.g. transport e070 owner");

        new Label(c, SWT.NONE).setText("Max rows:");
        maxRows = new Spinner(c, SWT.BORDER);
        maxRows.setValues(q.maxRows, 1, 1_000_000, 0, 100, 1000);

        Label dl = new Label(c, SWT.NONE);
        dl.setText("Description:");
        dl.setLayoutData(new GridData(SWT.LEFT, SWT.TOP, false, false));
        description = new Text(c, SWT.MULTI | SWT.WRAP | SWT.BORDER | SWT.V_SCROLL);
        description.setText(q.description);
        GridData dd = new GridData(SWT.FILL, SWT.FILL, true, false);
        dd.heightHint = 60;
        description.setLayoutData(dd);

        Label sl = new Label(c, SWT.NONE);
        sl.setText("ABAP SQL:");
        sl.setLayoutData(new GridData(SWT.LEFT, SWT.TOP, false, false));
        sql = new Text(c, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
        sql.setFont(JFaceResources.getTextFont());
        sql.setText(q.sql);
        sql.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        sql.addModifyListener(e -> updateDetected());
        sql.addListener(SWT.Traverse, e -> {
            if (e.detail == SWT.TRAVERSE_RETURN) e.doit = false; // Enter makes a new line, not OK
        });

        new Label(c, SWT.NONE);
        detected = new Label(c, SWT.WRAP);
        detected.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(c, SWT.NONE);
        Label help = new Label(c, SWT.WRAP);
        help.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        help.setText("Placeholders: '{{tr}}'   '{{tr:upper}}'   '{{user|DEVELOPER}}' (default)   "
                + "IN ( {{objs:list,upper}} )   {{n:raw}} (no quote escaping).  Lines starting with * or \" are comments.");

        updateDetected();
        name.setFocus();
        return c;
    }

    private static Text field(Composite c, String label, String value) {
        new Label(c, SWT.NONE).setText(label);
        Text t = new Text(c, SWT.BORDER);
        t.setText(value);
        t.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return t;
    }

    private void updateDetected() {
        var ps = Params.find(sql.getText());
        detected.setText(ps.isEmpty() ? "No parameters." : "Parameters: " + ps.values().stream()
                .map(p -> p.name + (p.mods.isEmpty() ? "" : " (" + String.join(",", p.mods) + ")")
                        + (p.defaultValue.isEmpty() ? "" : " = " + p.defaultValue))
                .collect(Collectors.joining(", ")));
        detected.getParent().layout();
    }

    @Override
    protected void okPressed() {
        if (name.getText().isBlank() || sql.getText().isBlank()) {
            MessageDialog.openWarning(getShell(), title, "Name and SQL are required.");
            return;
        }
        q.name = name.getText().trim();
        q.tags = tags.getText().trim();
        q.description = description.getText().trim();
        q.sql = sql.getText().trim();
        q.maxRows = maxRows.getSelection();
        super.okPressed();
    }
}
