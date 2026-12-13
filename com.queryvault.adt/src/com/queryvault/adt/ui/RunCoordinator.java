package com.queryvault.adt.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import com.queryvault.adt.model.QuickBatch;
import com.queryvault.adt.model.SavedQuery;
import com.queryvault.adt.model.VaultFiles;
import com.queryvault.adt.result.QueryResult;
import com.queryvault.adt.result.ResultParser;
import com.queryvault.adt.result.ResultWriter;

/**
 * Turns a run request into tasks (one per system x query), asks for parameters, logs on,
 * runs one background job per system, and saves the files.
 * Two entry points: history mode (saved queries x ticked systems) and quick mode (a pasted batch).
 */
final class RunCoordinator {
    private RunCoordinator() {}

    /** One query on one system. {@code system == null} means the named system is not open in this workspace. */
    static final class Task {
        final int order;
        final AdtSystem system;
        final String missingSystem;
        final SavedQuery query;

        Task(int order, AdtSystem system, String missingSystem, SavedQuery query) {
            this.order = order;
            this.system = system;
            this.missingSystem = missingSystem;
            this.query = query;
        }
    }

    /** What a run is; kept so Ctrl+Alt+Q, L can repeat it. */
    static final class Plan {
        List<Task> tasks = new ArrayList<>();
        Map<String, String> values = new LinkedHashMap<>();
        String title = "";
        String script; // quick mode: the pasted text, saved next to the results
        boolean quick;
    }

    private static Plan last;

    // ------------------------------------------------------------------ history mode

    static void run(Shell shell, IWorkbenchPage page, List<SavedQuery> queries, List<AdtSystem> systems) {
        if (systems.isEmpty()) {
            MessageDialog.openInformation(shell, "Query Vault", "Tick at least one system under \"Run on\".");
            return;
        }
        Plan plan = new Plan();
        plan.title = queries.size() == 1 ? queries.get(0).name : queries.size() + " queries";
        int order = 0;
        for (AdtSystem s : systems) {
            for (SavedQuery q : queries) plan.tasks.add(new Task(order++, s, null, q));
        }
        String header = plan.title + "  →  " + systems.stream().map(AdtSystem::label).collect(Collectors.joining(", "));
        if (askParams(shell, queries, plan, header)) execute(shell, page, plan);
    }

    // ------------------------------------------------------------------ quick mode

    /**
     * Runs a pasted batch. Systems come from the batch ({@code systems=}); queries without any use the ticked ones.
     * Returns false (after telling the user) if there was nothing runnable.
     */
    static boolean runQuick(Shell shell, IWorkbenchPage page, String text, List<AdtSystem> available,
            List<AdtSystem> ticked) {
        if (text == null || text.isBlank()
                || !QuickBatch.hasDirectives(text) && !QuickBatch.looksLikeSql(text)) {
            MessageDialog.openInformation(shell, "Query Vault — quick run",
                    "The clipboard doesn't contain a query batch.\n\n"
                            + "Copy a block that starts with  #qv batch …  or  #qv query …  (or a plain SELECT) and try again.");
            return false;
        }
        QuickBatch batch = QuickBatch.parse(text);
        if (batch.items.isEmpty()) {
            MessageDialog.openInformation(shell, "Query Vault — quick run", "The batch contains no SQL.");
            return false;
        }
        Plan plan = new Plan();
        plan.title = batch.title;
        plan.script = batch.source;
        plan.quick = true;
        List<SavedQuery> queries = new ArrayList<>();
        int order = 0;
        boolean usedTicked = false;
        for (QuickBatch.Item it : batch.items) {
            SavedQuery q = new SavedQuery();
            q.name = it.name;
            q.sql = it.sqlText();
            q.maxRows = it.rows;
            queries.add(q);

            List<String> names = batch.systemsFor(it);
            if (names == null) {
                usedTicked = true;
                for (AdtSystem s : ticked) plan.tasks.add(new Task(order++, s, null, q));
                continue;
            }
            Set<AdtSystem> matched = new LinkedHashSet<>();
            for (String n : names) {
                boolean found = false;
                for (AdtSystem s : available) {
                    if (s.matches(n)) {
                        matched.add(s);
                        found = true;
                    }
                }
                if (!found) plan.tasks.add(new Task(order++, null, n, q));
            }
            for (AdtSystem s : matched) plan.tasks.add(new Task(order++, s, null, q));
        }
        if (plan.tasks.isEmpty()) {
            MessageDialog.openInformation(shell, "Query Vault — quick run", usedTicked
                    ? "The batch doesn't name any systems and none are ticked under \"Run on\"."
                    : "No systems to run on.");
            return false;
        }
        Set<String> targets = new LinkedHashSet<>();
        for (Task t : plan.tasks) targets.add(t.system != null ? t.system.label() : t.missingSystem);
        if (askParams(shell, queries, plan, plan.title + "  →  " + String.join(", ", targets))) {
            execute(shell, page, plan);
        }
        return true;
    }

    // ------------------------------------------------------------------ repeat

    static boolean hasLastRun() { return last != null; }

    /** Repeats the last run: same queries, same systems, same parameter values. */
    static void rerunLast(Shell shell, IWorkbenchPage page) {
        if (last == null) {
            MessageDialog.openInformation(shell, "Query Vault", "Nothing has been run yet in this Eclipse session.");
            return;
        }
        execute(shell, page, last);
    }

    // ------------------------------------------------------------------ shared

    private static boolean askParams(Shell shell, List<SavedQuery> queries, Plan plan, String header) {
        LinkedHashMap<String, Params.Param> params = Params.findAll(queries);
        if (params.isEmpty()) return true;
        ParamDialog d = new ParamDialog(shell, params.values(), header);
        if (d.open() != Window.OK) return false;
        plan.values.putAll(d.values());
        return true;
    }

    private static void execute(Shell shell, IWorkbenchPage page, Plan plan) {
        last = plan;

        // log on once per system (ADT's own dialog), in task order
        Map<AdtSystem, List<Task>> bySystem = new LinkedHashMap<>();
        List<Task> missing = new ArrayList<>();
        for (Task t : plan.tasks) {
            if (t.system == null) missing.add(t);
            else bySystem.computeIfAbsent(t.system, k -> new ArrayList<>()).add(t);
        }
        for (AdtSystem s : new ArrayList<>(bySystem.keySet())) {
            try {
                if (!AdtBridge.ensureLoggedOn(s, PlatformUI.getWorkbench().getProgressService())) bySystem.remove(s);
            } catch (Throwable t) {
                // logon helper unavailable or failed: the query itself will report the real problem
            }
        }
        int total = missing.size();
        for (List<Task> l : bySystem.values()) total += l.size();
        if (total == 0) return;

        ResultsView view;
        try {
            view = (ResultsView) page.showView(ResultsView.ID);
        } catch (Exception e) {
            MessageDialog.openError(shell, "Query Vault", "Cannot open the results view: " + e);
            return;
        }
        long runId = view.beginRun(total);
        Display display = shell.getDisplay();
        List<QueryResult> all = new ArrayList<>();
        AtomicInteger remaining = new AtomicInteger(bySystem.size() + 1);

        String available = AdtBridge.discoverSystems().stream().map(AdtSystem::label).collect(Collectors.joining(", "));
        for (Task t : missing) {
            QueryResult r = base(t, null, plan.values);
            r.systemLabel = t.missingSystem;
            r.sid = t.missingSystem;
            r.error = "System \"" + t.missingSystem + "\" is not open in this workspace. Open its ABAP project in "
                    + "Project Explorer, or check the name. Open systems: " + (available.isEmpty() ? "none" : available);
            synchronized (all) {
                all.add(r);
            }
            view.addResult(runId, r);
        }
        if (remaining.decrementAndGet() == 0) finish(display, view, runId, all, plan);

        for (Map.Entry<AdtSystem, List<Task>> e : bySystem.entrySet()) {
            AdtSystem s = e.getKey();
            List<Task> tasks = e.getValue();
            Job job = new Job("Query Vault on " + s.label()) {
                @Override
                protected IStatus run(IProgressMonitor monitor) {
                    SubMonitor sub = SubMonitor.convert(monitor, tasks.size());
                    for (Task t : tasks) {
                        QueryResult r = base(t, s, plan.values);
                        long t0 = System.nanoTime();
                        try {
                            byte[] xml = AdtBridge.runSql(s, r.sql, t.query.maxRows, sub.split(1));
                            ResultParser.parseInto(xml, r);
                        } catch (OperationCanceledException ex) {
                            r.error = "Cancelled";
                        } catch (Throwable ex) {
                            r.error = AdtBridge.describe(ex);
                        }
                        r.durationMs = (System.nanoTime() - t0) / 1_000_000;
                        synchronized (all) {
                            all.add(r);
                        }
                        display.asyncExec(() -> view.addResult(runId, r));
                        if (monitor.isCanceled()) break;
                    }
                    if (remaining.decrementAndGet() == 0) finish(display, view, runId, all, plan);
                    return Status.OK_STATUS;
                }
            };
            job.schedule();
        }
    }

    private static QueryResult base(Task t, AdtSystem s, Map<String, String> values) {
        QueryResult r = new QueryResult();
        r.order = t.order;
        if (s != null) {
            r.systemLabel = s.label();
            r.sid = s.sid;
            r.client = s.client;
            r.projectName = s.projectName;
        }
        r.queryName = t.query.name;
        for (String p : Params.find(t.query.sql).keySet()) r.params.put(p, values.getOrDefault(p, ""));
        r.sql = Params.apply(t.query.sql, values);
        return r;
    }

    private static void finish(Display display, ResultsView view, long runId, List<QueryResult> all, Plan plan) {
        List<QueryResult> ordered;
        synchronized (all) {
            ordered = new ArrayList<>(all);
        }
        ordered.sort(Comparator.comparingInt(r -> r.order));
        File bundle = null;
        String error = null;
        try {
            File dir = ResultWriter.newRunFolder(VaultFiles.resultsRoot(), plan.title);
            bundle = ResultWriter.write(dir, ordered, plan.title, plan.script);
        } catch (Exception e) {
            error = e.toString();
        }
        File b = bundle;
        String err = error;
        boolean copyPath = plan.quick;
        display.asyncExec(() -> view.endRun(runId, ordered, b, err, copyPath));
    }
}
