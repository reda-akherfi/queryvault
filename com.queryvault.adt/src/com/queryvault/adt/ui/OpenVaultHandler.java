package com.queryvault.adt.ui;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.handlers.HandlerUtil;

/** Ctrl+Alt+Q: bring up the vault with the cursor in the search box. */
public class OpenVaultHandler extends AbstractHandler {
    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        IWorkbenchWindow w = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        try {
            IViewPart v = w.getActivePage().showView(QueryVaultView.ID);
            if (v instanceof QueryVaultView) ((QueryVaultView) v).focusSearch();
        } catch (PartInitException e) {
            throw new ExecutionException("Cannot open Query Vault", e);
        }
        return null;
    }
}
