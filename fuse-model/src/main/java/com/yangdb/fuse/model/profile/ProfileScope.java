package com.yangdb.fuse.model.profile;

/*-
 * #%L
 * fuse-model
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

import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.schema.MaterializedStatus;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * F3: the profile of one call ({@code ?profile=true} on a {@code /run} route or {@code nextPageData}), see
 * docs/revival/F3_PROFILE.md. The route opens it on its thread and closes it after the call; the code on the query's
 * path finds it with {@link #current()}, which is {@code null} when the call is not profiled (but see {@link #openRequestTimes}). Every hook does that one
 * read first and nothing else when it is {@code null}, so a call that is not profiled allocates nothing for it.
 * <p>
 * Requests are counted when they are sent, on the calling thread, into the bucket of what is running then: the
 * planner while the {@link Phase#PLAN} phase runs, else the current step, else {@code unattributed}. Their hits and
 * times are added when the response arrives, which may be on another thread, so the buckets are guarded by this.
 */
public final class ProfileScope {
    /** the parts of a call that are timed; time is counted to the innermost phase running */
    public enum Phase {TRANSLATE, REWRITE, PLAN, EXECUTE, ROWS}

    /** {@code call} of a profile from a {@code /run} route */
    public static final String RUN = "run";
    /** {@code call} of a profile from {@code nextPageData} */
    public static final String PAGE = "page";

    private static final ThreadLocal<ProfileScope> CURRENT = new ThreadLocal<>();

    /** the profile of the call running on this thread, or {@code null} when it is not profiled */
    public static ProfileScope current() {
        return CURRENT.get();
    }

    /** starts profiling the call running on this thread; {@link #close()} it when the call ends */
    public static ProfileScope open(String call) {
        ProfileScope scope = new ProfileScope(call);
        CURRENT.set(scope);
        return scope;
    }

    /**
     * as {@link #open}, for the pages of a projection, which are timed also when the call is not profiled: request times only, no ids of what the steps
     * produce, so the scope does not grow with the rows read
     */
    public static ProfileScope openRequestTimes() {
        ProfileScope scope = open(PAGE);
        scope.countsIds = false;
        return scope;
    }

    /** enters a phase of the current call when it is profiled; returns what {@link #exitPhase} needs */
    public static Phase enterPhase(Phase phase) {
        ProfileScope scope = current();
        return scope == null ? null : scope.enter(phase);
    }

    /** leaves the phase {@link #enterPhase} entered, back to {@code previous} */
    public static void exitPhase(Phase previous) {
        ProfileScope scope = current();
        if (scope != null) {
            scope.exit(previous);
        }
    }

    //region Constructors
    ProfileScope(String call) {
        this.call = call;
    }
    //endregion

    //region Phases
    public Phase enter(Phase next) {
        long now = System.nanoTime();
        if (this.phase != null) {
            this.phaseNanos[this.phase.ordinal()] += now - this.phaseMark;
        }
        Phase previous = this.phase;
        this.phase = next;
        this.phaseMark = now;
        return previous;
    }

    public void exit(Phase previous) {
        long now = System.nanoTime();
        if (this.phase != null) {
            this.phaseNanos[this.phase.ordinal()] += now - this.phaseMark;
        }
        this.phase = previous;
        this.phaseMark = now;
    }

    /** the time spent in a phase so far, in nanoseconds */
    public long phaseNanos(Phase phase) {
        return this.phaseNanos[phase.ordinal()];
    }
    //endregion

    //region Steps
    /** runs {@code body} as the work of a step: the requests it sends are the step's */
    public <T> T inStep(String step, Supplier<T> body) {
        String previous = enterStep(step);
        try {
            return body.get();
        } finally {
            this.step = previous;
        }
    }

    /**
     * the step's results: pulling them runs as the step (a search is lazy, its requests go out as it is read), and
     * the distinct ids of what they return are the step's {@code actual}
     */
    public <E> Iterator<E> attribute(String step, Iterator<E> results, Function<? super E, Object> id) {
        return new Iterator<E>() {
            @Override
            public boolean hasNext() {
                String previous = enterStep(step);
                try {
                    return results.hasNext();
                } finally {
                    ProfileScope.this.step = previous;
                }
            }

            @Override
            public E next() {
                String previous = enterStep(step);
                try {
                    E element = results.next();
                    produced(step, element == null ? null : id.apply(element));
                    return element;
                } finally {
                    ProfileScope.this.step = previous;
                }
            }
        };
    }

    private String enterStep(String next) {
        String previous = this.step;
        this.step = next;
        return previous;
    }

    /** counts an element a step produced, by id */
    public synchronized void produced(String step, Object id) {
        if (this.countsIds && step != null && id != null) {
            bucket(step).ids.add(id);
        }
    }
    //endregion

    //region Requests
    /** counts a request of a kind ({@code search}, {@code scroll}, ...) as it is sent; returns its token */
    public synchronized Sent sent(String kind) {
        Bucket bucket = this.phase == Phase.PLAN ? this.planner
                : this.step != null ? bucket(this.step) : this.unattributed;
        bucket.requests.merge(kind, 1, Integer::sum);
        return new Sent(bucket, System.nanoTime());
    }

    /** adds a response: OpenSearch's {@code took}, the hits it returned and the total it matched */
    public synchronized void received(Sent sent, long tookMs, long hits, long totalHits) {
        answered(sent);
        sent.bucket.tookMs += tookMs;
        sent.bucket.hits += hits;
        sent.bucket.totalHits += totalHits;
    }

    /** adds the time of a request that failed */
    public synchronized void failed(Sent sent) {
        answered(sent);
    }

    private void answered(Sent sent) {
        long nanos = System.nanoTime() - sent.start;
        sent.bucket.nanos += nanos;
        this.requestNanos += nanos;
    }

    /** the time of every request answered so far, in nanoseconds, whatever sent it */
    public synchronized long requestNanos() {
        return this.requestNanos;
    }

    private Bucket bucket(String step) {
        return this.steps.computeIfAbsent(step, key -> new Bucket());
    }
    //endregion

    //region Result
    /** what the profile reports about the call: the query, cursor and page it ran, and the plan the steps follow */
    public void attach(String queryId, String cursorId, String pageId, PlanWithCost<Plan, PlanDetailedCost> plan) {
        this.queryId = queryId;
        this.cursorId = cursorId;
        this.pageId = pageId;
        this.plan = plan;
    }

    /** F51.3: how old the ontology's materialized entities are */
    public void setMaterialized(List<MaterializedStatus> materialized) {
        this.materialized = materialized;
    }

    /** ends profiling on this thread */
    public void close() {
        if (CURRENT.get() == this) {
            CURRENT.remove();
        }
    }

    /** the profile so far */
    public synchronized QueryProfile toProfile() {
        return QueryProfile.of(this);
    }

    String getCall() {
        return call;
    }

    String getQueryId() {
        return queryId;
    }

    String getCursorId() {
        return cursorId;
    }

    String getPageId() {
        return pageId;
    }

    PlanWithCost<Plan, PlanDetailedCost> getPlan() {
        return plan;
    }

    List<MaterializedStatus> getMaterialized() {
        return materialized;
    }

    Map<String, Bucket> getSteps() {
        return steps;
    }

    Bucket getPlanner() {
        return planner;
    }

    Bucket getUnattributed() {
        return unattributed;
    }
    //endregion

    /** a request on its way: where it is counted and when it was sent */
    public static final class Sent {
        private final Bucket bucket;
        private final long start;

        private Sent(Bucket bucket, long start) {
            this.bucket = bucket;
            this.start = start;
        }
    }

    /** what was counted for a step, the planner or nothing in particular */
    static final class Bucket {
        final Map<String, Integer> requests = new TreeMap<>();
        long hits;
        long totalHits;
        long nanos;
        long tookMs;
        final Set<Object> ids = new HashSet<>();

        int requestCount() {
            return requests.values().stream().mapToInt(Integer::intValue).sum();
        }

        void addAll(Bucket other) {
            other.requests.forEach((kind, count) -> requests.merge(kind, count, Integer::sum));
            hits += other.hits;
            totalHits += other.totalHits;
            nanos += other.nanos;
            tookMs += other.tookMs;
        }
    }

    //region Fields
    private final String call;
    private final long[] phaseNanos = new long[Phase.values().length];
    private Phase phase;
    private long phaseMark;
    private String step;
    private boolean countsIds = true;
    private long requestNanos;
    private final Map<String, Bucket> steps = new LinkedHashMap<>();
    private final Bucket planner = new Bucket();
    private final Bucket unattributed = new Bucket();
    private String queryId;
    private String cursorId;
    private String pageId;
    private PlanWithCost<Plan, PlanDetailedCost> plan;
    private List<MaterializedStatus> materialized;
    //endregion
}
