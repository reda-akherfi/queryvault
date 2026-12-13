package com.queryvault.adt.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.jface.action.IStatusLineManager;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.handlers.HandlerUtil;

import com.queryvault.adt.adt.AdtBridge;
import com.queryvault.adt.adt.AdtSystem;
import com.queryvault.adt.model.StateStore;
import com.queryvault.adt.model.VaultFiles;
import com.queryvault.adt.result.ResultWriter;

/**
 * One handler for all Query Vault keyboard commands (see plugin.xml). Default keys: Ctrl+Alt+Q, then a letter.
 */
public class VaultCommands extends AbstractHandler {
    static final String PREFIX = "com.queryvault.adt.";

    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        IWorkbenchWindow window = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        IWorkbenchPage page = window.getActivePage();
        Shell shell = window.getShell();
        String id = event.getCommand().getId().substring(PREFIX.length());
        try {
            switch (id) {
                case "open": {
                    IViewPart v = page.showView(QueryVaultView.ID);
                    if (v instanceof QueryVaultView) ((QueryVaultView) v).focusSearch();
                    break;
                }
                case "quickRun": {
                    QueryVaultView v = (QueryVaultView) page.findView(QueryVaultView.ID);
                    if (v != null) {
                        v.quickRunFromClipboard();
                        break;
                    }
                    // vault view not open: use every open system, and the ticked ones remembered from last time
                    List<AdtSystem> available = AdtBridge.discoverSystems();
                    Set<String> remembered = StateStore.selectedSystems();
                    List<AdtSystem> ticked = new ArrayList<>();
                    for (AdtSystem s : available) {
                        if (remembered.contains(s.projectName)) ticked.add(s);
                    }
                    RunCoordinator.runQuick(shell, page, Desktop.clipboardText(), available, ticked);
                    break;
                }
                case "showResults":
                    page.showView(ResultsView.ID);
                    break;
                case "rerun":
                    RunCoordinator.rerunLast(shell, page);
                    break;
                case "newQuery": {
                    IViewPart v = page.showView(QueryVaultView.ID);
                    if (v instanceof QueryVaultView) ((QueryVaultView) v).newQuery();
                    break;
                }
                case "copyPath": {
                    File b = latestBundle(page);
                    if (b == null) {
                        noResults(shell);
                        break;
                    }
                    Desktop.copy(Desktop.folderPath(b));
                    feedback(page, "Query Vault: copied " + Desktop.folderPath(b) + "  (paste it into the upload dialog)");
                    break;
                }
                case "copyText": {
                    ResultsView rv = (ResultsView) page.findView(ResultsView.ID);
                    if (rv != null && !rv.results().isEmpty()) {
                        Desktop.copy(ResultWriter.toText(rv.results()));
                        feedback(page, "Query Vault: copied " + rv.results().size() + " result(s) as text");
                        break;
                    }
                    File b = latestBundle(page);
                    if (b == null) {
                        noResults(shell);
                        break;
                    }
                    Desktop.copy(new String(Files.readAllBytes(b.toPath()), StandardCharsets.UTF_8));
                    feedback(page, "Query Vault: copied the last saved run (XML) from " + b.getParentFile().getName());
                    break;
                }
                case "openFolder": {
                    File b = latestBundle(page);
                    Desktop.reveal(b != null ? b : VaultFiles.resultsRoot());
                    break;
                }
                default:
                    throw new ExecutionException("Unknown Query Vault command " + id);
            }
        } catch (ExecutionException e) {
            throw e;
        } catch (Exception e) {
            throw new ExecutionException("Query Vault: " + e.getMessage(), e);
        }
        return null;
    }

    /** The current run's file if the Results view has one, else the newest run saved on disk. */
    private static File latestBundle(IWorkbenchPage page) {
        ResultsView rv = (ResultsView) page.findView(ResultsView.ID);
        if (rv != null && rv.bundle() != null && rv.bundle().isFile()) return rv.bundle();
        return ResultWriter.latestBundle(VaultFiles.resultsRoot());
    }

    private static void noResults(Shell shell) {
        MessageDialog.openInformation(shell, "Query Vault", "There are no saved results yet. Run a query first.");
    }

    /** Short confirmation in Eclipse's status bar (bottom of the window), and in the Results view if it is open. */
    private static void feedback(IWorkbenchPage page, String text) {
        IWorkbenchPart part = page.getActivePart();
        IStatusLineManager sl = null;
        if (part instanceof IViewPart) sl = ((IViewPart) part).getViewSite().getActionBars().getStatusLineManager();
        else if (part instanceof IEditorPart) sl = ((IEditorPart) part).getEditorSite().getActionBars().getStatusLineManager();
        if (sl != null) sl.setMessage(text);
        ResultsView rv = (ResultsView) page.findView(ResultsView.ID);
        if (rv != null) rv.showMessage("✓ " + text.replace("Query Vault: ", ""));
    }
}
