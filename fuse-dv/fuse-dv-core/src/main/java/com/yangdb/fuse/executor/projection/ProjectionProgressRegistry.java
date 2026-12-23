package com.yangdb.fuse.executor.projection;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.google.inject.Singleton;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.transport.ProjectionProgress;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The progress of each query's projection (ROADMAP F22.3), kept in memory by query id and updated after every bulk
 * write. It is this engine's only: a restart, or another engine, does not know it. Keeping it where every engine
 * can read it comes with F35 (durable task state).
 * <p>
 * Also owns the small bounded pool that drains a projection started with {@code async=true}; its threads are
 * daemons, so they never hold the engine up at shutdown.
 */
@Singleton
public class ProjectionProgressRegistry {
    public static final int DEFAULT_THREADS = 2;
    /** finished records kept at most; the oldest finished ones go first, running ones are never dropped */
    public static final int MAX_FINISHED = 1000;

    private final Map<String, ProjectionProgress> records = new LinkedHashMap<>();
    private final ExecutorService executor;

    public ProjectionProgressRegistry() {
        this(DEFAULT_THREADS);
    }

    public ProjectionProgressRegistry(int threads) {
        AtomicInteger n = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(Math.max(1, threads), r -> {
            Thread t = new Thread(r, "projection-drain-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    /** the pool that runs async drains */
    public ExecutorService executor() {
        return executor;
    }

    /** a drain starts; it replaces the record of an earlier one on the same query */
    public synchronized ProjectionProgress start(String queryId) {
        ProjectionProgress p = new ProjectionProgress(queryId, System.currentTimeMillis());
        records.put(queryId, p);
        return p.copy();
    }

    /** a bulk write finished: {@code rows} documents saved, {@code errors} refused */
    public synchronized void page(String queryId, long rows, long errors) {
        ProjectionProgress p = records.get(queryId);
        if (p != null) {
            p.setRows(p.getRows() + rows);
            p.setPages(p.getPages() + 1);
            p.setErrors(p.getErrors() + errors);
        }
    }

    /** adds where a page's time went, the last (empty) page's too; see {@link ProjectionProgress} for the phases */
    public synchronized void time(String queryId, long readNanos, long engineNanos, long writeNanos) {
        ProjectionProgress p = records.get(queryId);
        if (p != null) {
            p.setReadNanos(p.getReadNanos() + readNanos);
            p.setEngineNanos(p.getEngineNanos() + engineNanos);
            p.setWriteNanos(p.getWriteNanos() + writeNanos);
        }
    }

    /** Q72: what cut the rows short ({@code onBreach: truncate}, or the engine's cap on a LIMIT), null when nothing did */
    public synchronized void truncated(String queryId, BudgetBreach breach) {
        ProjectionProgress p = records.get(queryId);
        if (p != null) {
            p.setTruncated(breach);
        }
    }

    /** every row was read; {@code refused} says why some were not saved, null when all were */
    public void done(String queryId, Throwable refused) {
        finish(queryId, ProjectionProgress.State.done, refused == null ? null : describe(refused));
    }

    public void failed(String queryId, Throwable cause) {
        finish(queryId, ProjectionProgress.State.failed, describe(cause));
    }

    /**
     * the error and every cause and suppressed error under it, each text once, joined by "; caused by: ". A failed
     * search says only "all shards failed" at the top; the shard's reason (e.g. a scroll that is gone) is below it (Q70).
     */
    static String describe(Throwable error) {
        java.util.Set<String> texts = new java.util.LinkedHashSet<>();
        java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Deque<Throwable> todo = new java.util.ArrayDeque<>();
        todo.add(error);
        while (!todo.isEmpty()) {
            Throwable t = todo.poll();
            if (!seen.add(t)) continue;
            texts.add(t.getMessage() != null ? t.getMessage() : t.toString());
            todo.addAll(java.util.Arrays.asList(t.getSuppressed()));
            if (t.getCause() != null) todo.add(t.getCause());
        }
        return String.join("; caused by: ", texts);
    }

    private synchronized void finish(String queryId, ProjectionProgress.State state, String error) {
        ProjectionProgress p = records.get(queryId);
        if (p != null) {
            p.setState(state);
            p.setError(error);
            p.setFinishedAt(System.currentTimeMillis());
        }
        trim();
    }

    /** forgets a query's record, unless its drain is still running; true when one was removed */
    public synchronized boolean remove(String queryId) {
        ProjectionProgress p = records.get(queryId);
        if (p == null || p.getState() == ProjectionProgress.State.running) {
            return false;
        }
        records.remove(queryId);
        return true;
    }

    /** forgets every finished record that finished before {@code cutoffMillis}; returns how many */
    public synchronized int removeFinishedBefore(long cutoffMillis) {
        int before = records.size();
        records.values().removeIf(p -> p.getState() != ProjectionProgress.State.running
                && p.getFinishedAt() != null && p.getFinishedAt() < cutoffMillis);
        return before - records.size();
    }

    /** the number of records held, running or finished */
    public synchronized int size() {
        return records.size();
    }

    // keeps at most MAX_FINISHED finished records, dropping those that finished first
    private void trim() {
        long finished = records.values().stream().filter(p -> p.getState() != ProjectionProgress.State.running).count();
        if (finished <= MAX_FINISHED) {
            return;
        }
        records.values().stream()
                .filter(p -> p.getState() != ProjectionProgress.State.running)
                .sorted(Comparator.comparing(ProjectionProgress::getFinishedAt))
                .limit(finished - MAX_FINISHED)
                .map(ProjectionProgress::getQueryId)
                .collect(java.util.stream.Collectors.toList())
                .forEach(records::remove);
    }

    /** the query's progress, or empty when this engine has no projection of it */
    public synchronized Optional<ProjectionProgress> get(String queryId) {
        return Optional.ofNullable(records.get(queryId)).map(ProjectionProgress::copy);
    }
}
