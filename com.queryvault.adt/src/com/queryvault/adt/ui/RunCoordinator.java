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
        Map<SavedQuery, QState> states = states(plan.tasks, missing, bySystem);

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
            states.get(t.query).done(r);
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
                            if (monitor.isCanceled()) throw new OperationCanceledException();
                            List<String> statements = chained(r.sql, t, s, states, monitor);
                            runStatements(s, r, statements, t.query.maxRows, sub.split(1));
                        } catch (OperationCanceledException ex) {
                            r.error = "Cancelled";
                        } catch (SkipException ex) {
                            r.error = ex.getMessage();
                        } catch (Throwable ex) {
                            r.error = AdtBridge.describe(ex);
                        }
                        r.durationMs = (System.nanoTime() - t0) / 1_000_000;
                        synchronized (all) {
                            all.add(r);
                        }
                        states.get(t.query).done(r); // always, so queries waiting on this one never hang
                        display.asyncExec(() -> view.addResult(runId, r));
                    }
                    if (remaining.decrementAndGet() == 0) finish(display, view, runId, all, plan);
                    return Status.OK_STATUS;
                }
            };
            job.schedule();
        }
    }

    // ------------------------------------------------------------------ chaining

    /** A query failed or had nothing to work with; shown as the result's message, not as a crash. */
    static final class SkipException extends Exception {
        private static final long serialVersionUID = 1L;

        SkipException(String msg) { super(msg); }
    }

    /** Results of one query across all its systems; queries that reference it wait on {@link #latch}. */
    static final class QState {
        final int index;
        final java.util.concurrent.CountDownLatch latch;
        final List<QueryResult> results = new ArrayList<>();

        QState(int index, int tasks) {
            this.index = index;
            this.latch = new java.util.concurrent.CountDownLatch(tasks);
        }

        void done(QueryResult r) {
            synchronized (results) {
                results.add(r);
            }
            latch.countDown();
        }
    }

    private static Map<SavedQuery, QState> states(List<Task> tasks, List<Task> missing, Map<AdtSystem, List<Task>> bySystem) {
        Map<SavedQuery, Integer> counts = new LinkedHashMap<>();
        for (Task t : missing) counts.merge(t.query, 1, Integer::sum);
        for (List<Task> l : bySystem.values()) {
            for (Task t : l) counts.merge(t.query, 1, Integer::sum);
        }
        Map<SavedQuery, QState> out = new java.util.IdentityHashMap<>();
        int index = 0;
        for (Task t : tasks) {
            if (!out.containsKey(t.query)) out.put(t.query, new QState(index++, counts.getOrDefault(t.query, 0)));
        }
        return out;
    }

    /**
     * Waits for the queries this one references, then fills in their values.
     * Values come from the referenced query on the same system if it ran there, else from all its systems.
     */
    private static List<String> chained(String sql, Task t, AdtSystem s, Map<SavedQuery, QState> states,
            IProgressMonitor monitor) throws SkipException, InterruptedException {
        List<com.queryvault.adt.model.Chain.Ref> refs = com.queryvault.adt.model.Chain.refs(sql);
        if (refs.isEmpty()) return java.util.Collections.singletonList(sql);
        QState mine = states.get(t.query);
        Map<String, List<String>> values = new LinkedHashMap<>();
        for (com.queryvault.adt.model.Chain.Ref ref : refs) {
            QState src = null;
            String srcName = null;
            for (Map.Entry<SavedQuery, QState> e : states.entrySet()) {
                if (com.queryvault.adt.model.Chain.norm(e.getKey().name).equals(com.queryvault.adt.model.Chain.norm(ref.query))) {
                    src = e.getValue();
                    srcName = e.getKey().name;
                }
            }
            if (src == null) {
                throw new SkipException("Skipped: refers to a query named \"" + ref.query + "\", which is not in this run.");
            }
            if (src.index >= mine.index) {
                throw new SkipException("Skipped: \"" + srcName + "\" must come before this query in the batch.");
            }
            while (!src.latch.await(300, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                if (monitor.isCanceled()) throw new OperationCanceledException();
            }
            List<QueryResult> pool = new ArrayList<>();
            synchronized (src.results) {
                for (QueryResult r : src.results) {
                    if (r.ok() && r.projectName.equals(s.projectName)) pool.add(r);
                }
                if (pool.isEmpty()) {
                    for (QueryResult r : src.results) {
                        if (r.ok()) pool.add(r);
                    }
                }
            }
            if (pool.isEmpty()) throw new SkipException("Skipped: \"" + srcName + "\" failed, so there are no values to use.");
            java.util.LinkedHashSet<String> merged = new java.util.LinkedHashSet<>();
            boolean columnFound = false;
            for (QueryResult r : pool) {
                List<String> v = com.queryvault.adt.model.Chain.distinct(r.columns, r.rows, ref.column);
                if (v != null) {
                    columnFound = true;
                    merged.addAll(v);
                }
            }
            if (!columnFound) {
                throw new SkipException("Skipped: \"" + srcName + "\" has no column " + ref.column + ". Its columns: "
                        + String.join(", ", pool.get(0).columns));
            }
            values.put(ref.key(), new ArrayList<>(merged));
        }
        try {
            return com.queryvault.adt.model.Chain.expand(sql, values);
        } catch (IllegalStateException e) {
            throw new SkipException(e.getMessage());
        }
    }

    /** Runs one statement, or several chunks of a long value list, merging their rows into one result. */
    private static void runStatements(AdtSystem s, QueryResult r, List<String> statements, int maxRows,
            IProgressMonitor monitor) throws Exception {
        // record what is actually sent before sending, so a failure still shows the expanded SQL
        r.sql = statements.size() == 1 ? statements.get(0)
                : String.join("\n\n\" --- next chunk ---\n", statements);
        r.maxRows = maxRows;
        SubMonitor sub = SubMonitor.convert(monitor, statements.size());
        long total = 0;
        boolean totals = true;
        for (String sql : statements) {
            QueryResult part = new QueryResult();
            ResultParser.parseInto(AdtBridge.runSql(s, sql, maxRows, sub.split(1)), part);
            if (part.rows.size() >= maxRows) r.truncated = true; // hit the limit: there may be more
            if (r.columns.isEmpty()) {
                r.columns.addAll(part.columns);
                r.columnTexts.addAll(part.columnTexts);
            }
            r.rows.addAll(part.rows);
            try {
                total += Long.parseLong(part.totalRows.trim());
            } catch (NumberFormatException e) {
                totals = false;
            }
        }
        r.totalRows = totals ? Long.toString(total) : "";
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
