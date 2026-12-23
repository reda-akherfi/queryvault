package com.queryvault.adt.code;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Runs the "#qv code" blocks of one system, one after the other. Objects asked for twice are read once. */
public final class CodeRunner {

    public interface Progress {
        void step(int done, int total, String object);
    }

    private final CodeResolver.Sql sql;
    private final CodeFetcher fetcher;
    private final Map<String, CodeObject> cache = new HashMap<>();

    public CodeRunner(CodeResolver.Sql sql, CodeFetcher.Source source) {
        this.sql = sql;
        this.fetcher = new CodeFetcher(source, sql);
    }

    /** Never throws: every problem ends up in the result. */
    public void run(CodeRequest request, CodeResolver.Refs refs, CodeResult result, Progress progress,
            BooleanSupplier cancelled) {
        long t0 = System.nanoTime();
        try {
            new CodeResolver(sql, refs).resolve(request, result);
            List<CodeObject> objects = result.objects;
            for (int i = 0; i < objects.size(); i++) {
                CodeObject o = objects.get(i);
                if (o.error != null) continue;
                if (cancelled.getAsBoolean()) {
                    o.error = "Skipped: cancelled before it was read.";
                    continue;
                }
                progress.step(i, objects.size(), o.name);
                CodeObject known = cache.get(o.key());
                if (known != null && (known.tests || !o.tests)) {
                    copy(known, o);
                } else {
                    fetcher.fetch(o);
                    cache.put(o.key(), o);
                }
            }
        } catch (RuntimeException e) {
            result.error = CodeResolver.message(e);
        }
        result.durationMs = (System.nanoTime() - t0) / 1_000_000;
    }

    private static void copy(CodeObject from, CodeObject to) {
        to.tests = from.tests;
        to.parts.addAll(from.parts);
        to.partErrors.addAll(from.partErrors);
        to.error = from.error;
        for (String n : from.notes) if (!to.notes.contains(n)) to.notes.add(n);
    }
}
