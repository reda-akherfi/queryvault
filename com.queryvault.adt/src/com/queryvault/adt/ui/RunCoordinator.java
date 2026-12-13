package com.queryvault.adt.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

import com.queryvault.adt.adt.AdtBridge;
import com.queryvault.adt.adt.AdtSystem;
import com.queryvault.adt.model.Params;
import com.queryvault.adt.model.SavedQuery;
import com.queryvault.adt.model.VaultFiles;
import com.queryvault.adt.result.QueryResult;
import com.queryvault.adt.result.ResultParser;
import com.queryvault.adt.result.ResultWriter;

/** Asks for parameters, logs on, runs every query on every system (one background job per system), saves the files. */
final class RunCoordinator {
    private RunCoordinator() {}

    static void run(Shell shell, IWorkbenchPage page, List<SavedQuery> queries, List<AdtSystem> systems) {
        if (systems.isEmpty()) {
            MessageDialog.openInformation(shell, "Query Vault", "Tick at least one system under \"Run on\".");
            return;
        }
        LinkedHashMap<String, Params.Param> params = Params.findAll(queries);
        Map<String, String> values = new LinkedHashMap<>();
        if (!params.isEmpty()) {
            String header = queries.size() == 1 ? queries.get(0).name : queries.size() + " queries";
            header += "  →  " + systems.stream().map(AdtSystem::label).collect(Collectors.joining(", "));
            ParamDialog d = new ParamDialog(shell, params.values(), header);
            if (d.open() != Window.OK) return;
            values.putAll(d.values());
        }
        execute(shell, page, queries, systems, values);
    }

    // The last run, so Ctrl+Alt+Q, L can repeat it without asking again.
    private static List<SavedQuery> lastQueries;
    private static List<AdtSystem> lastSystems;
    private static Map<String, String> lastValues;

    static boolean hasLastRun() { return lastQueries != null; }

    /** Repeats the last run: same queries, same systems, same parameter values. */
    static void rerunLast(Shell shell, IWorkbenchPage page) {
        if (lastQueries == null) {
            MessageDialog.openInformation(shell, "Query Vault", "Nothing has been run yet in this Eclipse session.");
            return;
        }
        execute(shell, page, lastQueries, lastSystems, lastValues);
    }

    private static void execute(Shell shell, IWorkbenchPage page, List<SavedQuery> queries, List<AdtSystem> systems,
            Map<String, String> values) {
        lastQueries = new ArrayList<>(queries);
        lastSystems = new ArrayList<>(systems);
        lastValues = new LinkedHashMap<>(values);

        List<AdtSystem> ready = new ArrayList<>();
        for (AdtSystem s : systems) {
            try {
                if (AdtBridge.ensureLoggedOn(s, PlatformUI.getWorkbench().getProgressService())) ready.add(s);
            } catch (Throwable t) {
                ready.add(s); // logon helper unavailable or failed: the query itself will report the real problem
            }
        }
        if (ready.isEmpty()) return;

        ResultsView view;
        try {
            view = (ResultsView) page.showView(ResultsView.ID);
        } catch (Exception e) {
            MessageDialog.openError(shell, "Query Vault", "Cannot open the results view: " + e);
            return;
        }
        int total = ready.size() * queries.size();
        long runId = view.beginRun(total);
        Display display = shell.getDisplay();
        List<QueryResult> all = new ArrayList<>();
        AtomicInteger remaining = new AtomicInteger(ready.size());

        for (int si = 0; si < ready.size(); si++) {
            AdtSystem s = ready.get(si);
            Job job = new Job("Query Vault on " + s.label()) {
                @Override
                protected IStatus run(IProgressMonitor monitor) {
                    SubMonitor sub = SubMonitor.convert(monitor, queries.size());
                    for (SavedQuery q : queries) {
                        QueryResult r = new QueryResult();
                        r.systemLabel = s.label();
                        r.sid = s.sid;
                        r.client = s.client;
                        r.projectName = s.projectName;
                        r.queryName = q.name;
                        for (String p : Params.find(q.sql).keySet()) r.params.put(p, values.getOrDefault(p, ""));
                        r.sql = Params.apply(q.sql, values);
                        long t0 = System.nanoTime();
                        try {
                            byte[] xml = AdtBridge.runSql(s, r.sql, q.maxRows, sub.split(1));
                            ResultParser.parseInto(xml, r);
                        } catch (OperationCanceledException e) {
                            r.error = "Cancelled";
                        } catch (Throwable t) {
                            r.error = AdtBridge.describe(t);
                        }
                        r.durationMs = (System.nanoTime() - t0) / 1_000_000;
                        synchronized (all) {
                            all.add(r);
                        }
                        display.asyncExec(() -> view.addResult(runId, r));
                        if (monitor.isCanceled()) break;
                    }
                    if (remaining.decrementAndGet() == 0) finish(display, view, runId, all, ready, queries);
                    return Status.OK_STATUS;
                }
            };
            job.schedule();
        }
    }

    private static void finish(Display display, ResultsView view, long runId, List<QueryResult> all,
            List<AdtSystem> systems, List<SavedQuery> queries) {
        List<QueryResult> ordered = new ArrayList<>();
        synchronized (all) {
            for (AdtSystem s : systems) {
                for (SavedQuery q : queries) {
                    for (QueryResult r : all) {
                        if (r.projectName.equals(s.projectName) && r.queryName.equals(q.name) && !ordered.contains(r)) {
                            ordered.add(r);
                            break;
                        }
                    }
                }
            }
        }
        File bundle = null;
        String error = null;
        try {
            File dir = ResultWriter.newRunFolder(VaultFiles.resultsRoot());
            bundle = ResultWriter.write(dir, ordered);
        } catch (Exception e) {
            error = e.toString();
        }
        File b = bundle;
        String err = error;
        display.asyncExec(() -> view.endRun(runId, ordered, b, err));
    }
}
