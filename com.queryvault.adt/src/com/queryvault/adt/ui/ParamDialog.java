package com.queryvault.adt.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

import com.queryvault.adt.model.Params.Param;
import com.queryvault.adt.model.StateStore;

/** Asks once for every parameter used by the queries about to run. Prefilled with the last values used. */
class ParamDialog extends Dialog {
    private final List<Param> params;
    private final String header;
    private final List<Text> inputs = new ArrayList<>();
    private final Map<String, String> values = new LinkedHashMap<>();

    ParamDialog(Shell parent, Collection<Param> params, String header) {
        super(parent);
        this.params = new ArrayList<>(params);
        this.header = header;
    }

    Map<String, String> values() { return values; }

    @Override
    protected void configureShell(Shell shell) {
        super.configureShell(shell);
        shell.setText("Query parameters");
    }

    @Override
    protected boolean isResizable() { return true; }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite c = (Composite) super.createDialogArea(parent);
        c.setLayout(new GridLayout(2, false));
        Label h = new Label(c, SWT.WRAP);
        h.setText(header);
        GridData hd = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
        hd.widthHint = 480;
        h.setLayoutData(hd);

        for (Param p : params) {
            new Label(c, SWT.NONE).setText(p.name + ":");
            Text t = new Text(c, SWT.BORDER);
            String last = StateStore.lastParam(p.name);
            t.setText(last.isEmpty() ? p.defaultValue : last);
            if (!p.defaultValue.isEmpty()) t.setMessage("default: " + p.defaultValue);
            GridData td = new GridData(SWT.FILL, SWT.CENTER, true, false);
            td.widthHint = 360;
            t.setLayoutData(td);
            inputs.add(t);
            if (!p.hint().isEmpty()) {
                new Label(c, SWT.NONE);
                Label hint = new Label(c, SWT.NONE);
                hint.setText(p.hint());
                hint.setForeground(c.getDisplay().getSystemColor(SWT.COLOR_DARK_GRAY));
            }
        }
        if (!inputs.isEmpty()) {
            inputs.get(0).setFocus();
            inputs.get(0).selectAll();
        }
        return c;
    }

    @Override
    protected void okPressed() {
        for (int i = 0; i < params.size(); i++) {
            String v = inputs.get(i).getText().trim();
            values.put(params.get(i).name, v);
            StateStore.rememberParam(params.get(i).name, v);
        }
        super.okPressed();
    }
}
