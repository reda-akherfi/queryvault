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
import com.queryvault.adt.adt.AdtSource;
import com.queryvault.adt.adt.AdtSystem;
import com.queryvault.adt.code.CodeRequest;
import com.queryvault.adt.code.CodeResolver;
import com.queryvault.adt.code.CodeResult;
import com.queryvault.adt.code.CodeRunner;
import com.queryvault.adt.code.CodeWriter;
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
 * A batch can also ask for source code ("#qv code"). That runs in its own jobs and has its own files:
 * whatever happens there, the queries run, finish and are saved as if it weren't there.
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

    /** One "#qv code" block on one system. {@code system == null} means the named system is not open. */
    static final class CodeTask {
        final int order;
        final AdtSystem system;
        final String missingSystem;
        final QuickBatch.CodeBlock block;
        String note = "";

        CodeTask(int order, AdtSystem system, String missingSystem, QuickBatch.CodeBlock block) {
            this.order = order;
            this.system = system;
            this.missingSystem = missingSystem;
            this.block = block;
        }
    }

    /** What a run is; kept so Ctrl+Alt+Q, L can repeat it. */
    static final class Plan {
        List<Task> tasks = new ArrayList<>();
        List<CodeTask> codeTasks = new ArrayList<>();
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
        if (batch.items.isEmpty() && batch.codeBlocks.isEmpty()) {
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
        for (QuickBatch.CodeBlock c : batch.codeBlocks) {
            SavedQuery lines = new SavedQuery(); // never run: only so that its {{parameters}} are asked for as well
            lines.sql = c.text();
            queries.add(lines);
            usedTicked |= batch.systemsFor(c) == null;
            addCodeTasks(plan, c, batch.systemsFor(c), available, ticked);
        }
        if (plan.tasks.isEmpty() && plan.codeTasks.isEmpty()) {
            MessageDialog.openInformation(shell, "Query Vault — quick run", usedTicked
                    ? "The batch doesn't name any systems and none are ticked under \"Run on\"."
                    : "No systems to run on.");
            return false;
        }
        Set<String> targets = new LinkedHashSet<>();
        for (Task t : plan.tasks) targets.add(t.system != null ? t.system.label() : t.missingSystem);
        for (CodeTask t : plan.codeTasks) targets.add(t.system != null ? t.system.label() : t.missingSystem);
        if (askParams(shell, queries, plan, plan.title + "  →  " + String.join(", ", targets))) {
            execute(shell, page, plan);
        }
        return true;
    }

    /** Source code is the same in every client, so each system (SID) is read only once. */
    private static void addCodeTasks(Plan plan, QuickBatch.CodeBlock block, List<String> names, List<AdtSystem> available,
            List<AdtSystem> ticked) {
        Set<AdtSystem> matched = new LinkedHashSet<>();
        if (names == null) {
            matched.addAll(ticked);
        } else {
            for (String n : names) {
                boolean found = false;
                for (AdtSystem s : available) {
                    if (s.matches(n)) {
                        matched.add(s);
                        found = true;
                    }
                }
                if (!found) plan.codeTasks.add(new CodeTask(plan.codeTasks.size(), null, n, block));
            }
        }
        Map<String, CodeTask> bySid = new LinkedHashMap<>();
        for (AdtSystem s : matched) {
            CodeTask same = s.sid.isEmpty() ? null : bySid.get(s.sid);
            if (same != null) {
                same.note = "Read from " + same.system.label() + " only: source code is the same in every client of " + s.sid + ".";
                continue;
            }
            CodeTask t = new CodeTask(plan.codeTasks.size(), s, null, block);
            bySid.put(s.sid, t);
            plan.codeTasks.add(t);
        }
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
        Set<AdtSystem> declined = new LinkedHashSet<>();
        for (AdtSystem s : new ArrayList<>(bySystem.keySet())) {
            try {
                if (!AdtBridge.ensureLoggedOn(s, PlatformUI.getWorkbench().getProgressService())) {
                    bySystem.remove(s);
                    declined.add(s);
                }
            } catch (Throwable t) {
                // logon helper unavailable or failed: the query itself will report the real problem
            }
        }
        List<CodeTask> code = codeTasksAfterLogon(plan, bySystem.keySet(), declined);
        int total = missing.size() + code.size();
        for (List<Task> l : bySystem.values()) total += l.size();
        if (total == 0) return;
        boolean hasQueries = total > code.size();

        ResultsView view;
        try {
            view = (ResultsView) page.showView(ResultsView.ID);
        } catch (Exception e) {
            MessageDialog.openError(shell, "Query Vault", "Cannot open the results view: " + e);
            return;
        }
        long runId = view.beginRun(total);
        Display display = shell.getDisplay();
        Output output = new Output(plan, display, view, runId, hasQueries, !code.isEmpty());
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
        if (remaining.decrementAndGet() == 0 && hasQueries) output.queriesDone(all);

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
                    if (remaining.decrementAndGet() == 0) output.queriesDone(all);
                    return Status.OK_STATUS;
                }
            };
            job.schedule();
        }
        if (!code.isEmpty()) runCode(code, plan, output, states, available);
    }

    // ------------------------------------------------------------------ source code

    /** Code tasks that can run; asks for a logon where no query of this run did already. */
    private static List<CodeTask> codeTasksAfterLogon(Plan plan, Set<AdtSystem> loggedOn, Set<AdtSystem> declined) {
        List<CodeTask> out = new ArrayList<>();
        Set<AdtSystem> asked = new LinkedHashSet<>(loggedOn);
        for (CodeTask t : plan.codeTasks) {
            if (t.system != null && !declined.contains(t.system) && asked.add(t.system)) {
                try {
                    if (!AdtBridge.ensureLoggedOn(t.system, PlatformUI.getWorkbench().getProgressService())) declined.add(t.system);
                } catch (Throwable e) {
                    // the request itself will report the real problem
                }
            }
            if (t.system == null || !declined.contains(t.system)) out.add(t);
        }
        return out;
    }

    /** One background job per system, separate from the query jobs. */
    private static void runCode(List<CodeTask> tasks, Plan plan, Output output, Map<SavedQuery, QState> states, String available) {
        List<CodeResult> all = java.util.Collections.synchronizedList(new ArrayList<>());
        Map<AdtSystem, List<CodeTask>> bySystem = new LinkedHashMap<>();
        for (CodeTask t : tasks) {
            if (t.system != null) {
                bySystem.computeIfAbsent(t.system, k -> new ArrayList<>()).add(t);
                continue;
            }
            CodeResult r = codeBase(t);
            r.error = "System \"" + t.missingSystem + "\" is not open in this workspace. Open its ABAP project in "
                    + "Project Explorer, or check the name. Open systems: " + (available.isEmpty() ? "none" : available);
            all.add(r);
            output.view.addCode(output.runId, r);
        }
        AtomicInteger remaining = new AtomicInteger(bySystem.size());
        if (bySystem.isEmpty()) output.codeDone(all);

        for (Map.Entry<AdtSystem, List<CodeTask>> e : bySystem.entrySet()) {
            AdtSystem s = e.getKey();
            Job job = new Job("Query Vault code on " + s.label()) {
                @Override
                protected IStatus run(IProgressMonitor monitor) {
                    SubMonitor sub = SubMonitor.convert(monitor, 100);
                    CodeResolver.Sql sql = (statement, maxRows) -> {
                        QueryResult r = new QueryResult();
                        ResultParser.parseInto(AdtBridge.runSql(s, statement, maxRows, sub.setWorkRemaining(100).split(1)), r);
                        return r;
                    };
                    CodeRunner runner = new CodeRunner(cancellable(sql), path -> {
                        try {
                            return AdtSource.read(s, path, sub.setWorkRemaining(100).split(1));
                        } catch (OperationCanceledException ex) {
                            throw new SkipException("Skipped: cancelled.");
                        }
                    });
                    for (CodeTask t : e.getValue()) {
                        CodeResult r = codeBase(t);
                        try {
                            runCodeTask(t, r, runner, plan, output, states, sub);
                        } catch (Throwable ex) {
                            r.error = AdtBridge.describe(ex);
                        }
                        all.add(r);
                        output.display.asyncExec(() -> output.view.addCode(output.runId, r));
                    }
                    if (remaining.decrementAndGet() == 0) output.codeDone(all);
                    return Status.OK_STATUS;
                }
            };
            job.schedule();
        }
    }

    private static CodeResolver.Sql cancellable(CodeResolver.Sql sql) {
        return (statement, maxRows) -> {
            try {
                return sql.run(statement, maxRows);
            } catch (OperationCanceledException e) {
                throw new SkipException("Skipped: cancelled.");
            }
        };
    }

    private static void runCodeTask(CodeTask t, CodeResult r, CodeRunner runner, Plan plan, Output output,
            Map<SavedQuery, QState> states, SubMonitor monitor) throws Exception {
        CodeRequest request = CodeRequest.parse(t.block.name, Params.apply(t.block.text(), plan.values), t.block.max,
                t.block.tests, t.block.inactive);
        Set<String> cutOff = new LinkedHashSet<>();
        runner.run(request, ref -> {
            try {
                List<String> values = refValues(ref, Integer.MAX_VALUE, t.system, states, monitor, cutOff);
                if (values.isEmpty()) {
                    throw new SkipException("Skipped: \"" + ref.query + "\" returned no values for " + ref.column);
                }
                return values;
            } catch (OperationCanceledException e) {
                throw new SkipException("Skipped: cancelled.");
            }
        }, r, (done, total, name) -> {
            monitor.subTask(name);
            output.display.asyncExec(() -> output.view.codeProgress(output.runId, r.systemLabel, done + 1, total, name));
        }, monitor::isCanceled);
        for (String q : cutOff) {
            r.notes.add("The query \"" + q + "\" hit its row limit, so its list of names may be incomplete. Raise its rows=.");
        }
        if (r.error == null) {
            try {
                CodeWriter.writeObjects(output.folder(), r);
            } catch (Exception e) {
                r.notes.add("The individual files could not be written: " + e);
            }
        }
    }

    private static CodeResult codeBase(CodeTask t) {
        CodeResult r = new CodeResult();
        r.order = t.order;
        r.blockName = t.block.name;
        if (t.system != null) {
            r.systemLabel = t.system.label();
            r.sid = t.system.sid;
            r.client = t.system.client;
            r.projectName = t.system.projectName;
        } else {
            r.systemLabel = t.missingSystem;
        }
        if (!t.note.isEmpty()) r.notes.add(t.note);
        return r;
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
            values.put(ref.key(), refValues(ref, mine.index, s, states, monitor, null));
        }
        try {
            return com.queryvault.adt.model.Chain.expand(sql, values);
        } catch (IllegalStateException e) {
            throw new SkipException(e.getMessage());
        }
    }

    /**
     * Waits for the referenced query and returns the distinct values of the column.
     *
     * @param before position the referenced query must come before
     * @param cutOff collects the names of queries that hit their row limit; may be null
     */
    private static List<String> refValues(com.queryvault.adt.model.Chain.Ref ref, int before, AdtSystem s,
            Map<SavedQuery, QState> states, IProgressMonitor monitor, Set<String> cutOff)
            throws SkipException, InterruptedException {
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
        if (src.index >= before) {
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
            if (r.truncated && cutOff != null) cutOff.add(srcName);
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
        return new ArrayList<>(merged);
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
            r.noteStatement(part.rows.size(), part.totalRows, maxRows);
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

    // ------------------------------------------------------------------ files

    /** Saves a run. Queries and code finish independently; the last one of them completes the run in the view. */
    private static final class Output {
        final Plan plan;
        final Display display;
        final ResultsView view;
        final long runId;
        private final AtomicInteger open;
        private File folder;
        // written by one job, read after the countdown above
        private volatile List<QueryResult> results = new ArrayList<>();
        private volatile File bundle;
        private volatile List<CodeResult> code = new ArrayList<>();
        private volatile File codeFile;
        private volatile String error;

        Output(Plan plan, Display display, ResultsView view, long runId, boolean hasQueries, boolean hasCode) {
            this.plan = plan;
            this.display = display;
            this.view = view;
            this.runId = runId;
            this.open = new AtomicInteger((hasQueries ? 1 : 0) + (hasCode ? 1 : 0));
        }

        /** The run's folder; created by whoever needs it first. */
        synchronized File folder() {
            if (folder == null) folder = ResultWriter.newRunFolder(VaultFiles.resultsRoot(), plan.title);
            return folder;
        }

        void queriesDone(List<QueryResult> all) {
            List<QueryResult> ordered;
            synchronized (all) {
                ordered = new ArrayList<>(all);
            }
            ordered.sort(Comparator.comparingInt(r -> r.order));
            results = ordered;
            try {
                bundle = ResultWriter.write(folder(), ordered, plan.title, plan.script);
            } catch (Exception e) {
                failed(e);
            }
            done();
        }

        void codeDone(List<CodeResult> all) {
            List<CodeResult> ordered = new ArrayList<>(all);
            ordered.sort(Comparator.comparingInt(r -> r.order));
            code = ordered;
            try {
                codeFile = CodeWriter.writeCombined(folder(), ordered, plan.title);
                File batch = new File(folder(), ResultWriter.BATCH_NAME);
                if (plan.tasks.isEmpty() && plan.script != null) {
                    java.nio.file.Files.write(batch.toPath(), plan.script.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                failed(e);
            }
            done();
        }

        private synchronized void failed(Exception e) {
            error = error == null ? e.toString() : error + "; " + e;
        }

        private void done() {
            if (open.decrementAndGet() > 0) return;
            boolean copyPath = plan.quick;
            if (code.isEmpty()) {
                display.asyncExec(() -> view.endRun(runId, results, bundle, error, copyPath));
            } else {
                display.asyncExec(() -> view.endRunWithCode(runId, results, bundle, code, codeFile, error, copyPath));
            }
        }
    }
}
