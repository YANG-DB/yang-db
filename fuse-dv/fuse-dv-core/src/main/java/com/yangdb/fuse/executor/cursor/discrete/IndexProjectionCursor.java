package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.google.common.base.Throwables;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.*;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.projection.ProjectionAssignment;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import javaslang.Tuple2;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.index.IndexRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.yangdb.fuse.executor.projection.ProjectionIndex;
import static com.yangdb.fuse.model.results.AssignmentsQueryResult.Builder.instance;

/**
 * this cursor will create a new Index which is the query result projection and populate this index with the query results as the arrive
 */
public class IndexProjectionCursor extends PathsTraversalCursor {

    public static class Factory implements CursorFactory {
        /**
         * @param bulksInFlight see {@link #BULKS_IN_FLIGHT}
         * @param retry         the retries and the first wait of a refused bulk
         */
        public Factory(ProjectionProgressRegistry progress, int bulksInFlight, LoadSettings retry) {
            this.progress = progress;
            this.bulksInFlight = bulksInFlight;
            this.retry = retry;
        }

        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new IndexProjectionCursor((TraversalCursorContext) context, progress, bulksInFlight, retry);
        }
        //endregion

        private final ProjectionProgressRegistry progress;
        private final int bulksInFlight;
        private final LoadSettings retry;
    }

    /** config key: the bulk writes a projection has in flight at most; with 1 it waits for each before reading on */
    public static final String BULKS_IN_FLIGHT = "fuse.projection.bulk.inFlight";
    /** measured, see docs/benchmarks/PROJECTION_TIMING.md */
    public static final int DEFAULT_BULKS_IN_FLIGHT = 4;

    /**
     * This projection mapping is a single unified index containing the entire ontology wrapped into a single index so that
     * every type of query result can be indexed and queried for slice & dice type of questions
     * <p>
     * "properties": {
     *   "entityA": {
     *     "type": "nested",
     *     "properties": {
     *       "entityA_id": {
     *         "type": "integer",
     *       },
     *       "relationA": {
     *         "type": "nested",
     *         "properties": {
     *           "relationA_id": {
     *             "type": "integer",
     *           }
     *         }
     *       }
     *     }
     *   },
     *   "entityB": {
     *     "type": "nested",
     *     "properties": {
     *       "entityB_id": {
     *         "type": "integer",
     *       },
     *       "relationB": {
     *         "type": "nested",
     *         "properties": {
     *           "relationB_id": {
     *             "type": "integer",
     *           }
     *         }
     *       }
     *     }
     *   }
     *   }
     *
     */
    public IndexProjectionCursor(TraversalCursorContext context, ProjectionProgressRegistry progress, int bulksInFlight, LoadSettings retry) {
        super(context);
        this.progress = progress;
        this.bulks = new ParallelBulks(bulksInFlight, retry, context.getClient(), this::saved);
        withRelationshipEndStubs();
    }

    /**
     * The transformer, created on the first page: it numbers the rows (rowId) from one past the highest rowId already
     * saved for this query, so a second projection cursor on the same query continues the numbering, and one run again
     * on another engine task (F35.3b) numbers them as the first time.
     */
    private ProjectionTransformer transformer() {
        if (transformer == null) {
            // the ontology's own saved-results index, created with its mapping on the first save (ROADMAP F22.3)
            resolver = new PartitionResolver.StaticPartitionResolver(ProjectionIndex.ensure(this.context.getClient(), context.getOntology()));
            long firstRow = drain.firstRow(() -> ProjectionReader.nextRowId(this.context.getClient(), context.getQueryResource().getQueryMetadata().getId()));
            transformer = new ProjectionTransformer(new Ontology.Accessor(context.getOntology()), firstRow);
        }
        return transformer;
    }

    @Override
    public AssignmentsQueryResult getNextResults(int numResults) {
        AssignmentsQueryResult.Builder builder = instance();
        final Query pattern = context.getQueryResource().getQuery();
        builder.withPattern(pattern)
                .withQueryId(context.getQueryResource().getQueryMetadata().getId())
                .withCursorId(context.getCursorId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime());

        final String queryId = context.getQueryResource().getQueryMetadata().getId();
        if (drain == null || async() && progress.get(queryId).map(p -> p.getState() == ProjectionProgress.State.running).orElse(false)) {
            // it has ended (F35.3b), or a drain of this query is already running: report it, never start a second one
            return builder.build();
        }
        // busy from now, also while the drain waits for a pool thread: no client call marks the query as used. Once only:
        // its rows can't be read a second time, that takes the cursor to be opened again
        if (!started.compareAndSet(false, true)) {
            return builder.build();
        }
        progress.start(queryId);
        drain.begin();
        // Q72: the cursor's budget is bound to this thread only: a drain on a pool thread takes it along
        final BudgetScope budget = BudgetScope.current();
        if (async()) {
            try {
                progress.executor().submit(() -> drain(queryId, numResults, budget));
            } catch (RuntimeException e) { // the pool refused it (shut down)
                drainEnded(e);
                progress.failed(queryId, e);
            }
        } else {
            drain(queryId, numResults, budget);
        }

        return builder.build();
    }

    /** true while a drain is queued or running: its query must not expire under it (Q70) */
    @Override
    public boolean isBusy() {
        return started.get() && !ended;
    }

    /** the one it was given last is the one it reads for: they are all of this cursor */
    @Override
    public boolean takeDrain(Drain drain) {
        if (!started.get()) {
            this.drain = drain;
        }
        return true;
    }

    /** idle before the record says it ended: whoever sees `done` or `failed` finds the cursor idle, and its end saved */
    private Throwable drainEnded(Throwable failure) {
        try {
            drain.end(failure);
            return failure;
        } catch (RuntimeException e) { // another engine task holds the cursor
            return failure == null ? e : failure;
        } finally {
            ended = true;
        }
    }

    private boolean async() {
        return context.getCursorRequest() instanceof ProjectionCursorRequest
                && ((ProjectionCursorRequest) context.getCursorRequest()).isAsync();
    }

    /** pages through the query, saving each page, until it is empty; progress is updated as each bulk write is answered */
    private void drain(String queryId, int numResults, BudgetScope budget) {
        Throwable failure = null;
        try {
            savePages(queryId, numResults, budget);
        } catch (RuntimeException | Error e) { // never let a failure kill the pool thread
            failure = e;
        }
        failure = drainEnded(failure);
        RuntimeException refused = takeRefusals();
        if (failure == null) {
            BudgetBreach stopped = budget == null ? null : budget.getBreach();
            progress.done(queryId, refused, stopped != null || budget == null ? stopped : budget.getFlagged());
            return;
        }
        if (refused != null) {
            failure.addSuppressed(refused);
        }
        progress.failed(queryId, failure);
        if (!async()) {
            Throwables.throwIfUnchecked(failure);
        }
        // nobody gets this error back but the progress record: the whole of it, with its causes, goes to the log
        LOGGER.warn("projection of query {} failed", queryId, failure);
    }

    /** returns or throws only when no bulk is in flight */
    private void savePages(String queryId, int numResults, BudgetScope budget) {
        try {
            boolean empty;
            do {
                empty = readPage(numResults, budget).getAssignments().isEmpty();
            } while (!empty);
            awaitBulks(queryId, bulks::finish);
        } catch (RuntimeException | Error e) {
            awaitBulks(queryId, bulks::abandon);
            throw e;
        }
    }

    /**
     * one page under the cursor's budget (null outside a page call). A blocking drain runs inside its page call, whose
     * {@code timeoutMs} covers all its pages (Q68: only its nodes may start again); no call waits for an async one, so
     * each of its pages runs as a page call of its own (Q72)
     */
    private AssignmentsQueryResult readPage(int numResults, BudgetScope budget) {
        if (budget != null && async()) {
            return budget.run(() -> super.getNextResults(numResults));
        }
        if (budget != null) {
            budget.newPage();
        }
        return super.getNextResults(numResults);
    }

    private void awaitBulks(String queryId, Runnable wait) {
        long start = System.nanoTime();
        wait.run();
        progress.time(queryId, 0, 0, System.nanoTime() - start);
    }

    /** a bulk is answered: only now its rows count as saved; one that failed as a whole counts as one error */
    void saved(Response bulk) {
        progress.page(context.getQueryResource().getQueryMetadata().getId(), bulk.getSuccesses().size(), bulk.getFailures().size());
        synchronized (refusals) {
            for (FuseError refusal : bulk.getFailures()) {
                if (refusals.size() < MAX_REFUSALS) {
                    // the texts name the document: two that differ only in numbers (ids are numbers) are one cause
                    refusals.putIfAbsent(String.valueOf(refusal.getErrorDescription()).replaceAll("-?\\d+", ""), refusal);
                }
            }
        }
    }

    /** the causes of the refused documents as one error, or null when none was refused */
    private RuntimeException takeRefusals() {
        synchronized (refusals) {
            if (refusals.isEmpty()) {
                return null;
            }
            RuntimeException refused = new IllegalStateException("some rows were not saved");
            refusals.values().forEach(refusal -> refused.addSuppressed(new FuseError.FuseErrorException(refusal.getErrorDescription(), refusal)));
            refusals.clear();
            return refused;
        }
    }

    /** reads the next page and sends its rows; returns the rows read, saved or not yet */
    protected AssignmentsQueryResult toQuery(int numResults) {
        // the page's searches are timed by the call's profile when it has one, else by a scope of the page's own (a
        // null check per element, no ids kept): the read time is what they took, the engine time the rest (F3's hooks)
        ProfileScope profiled = ProfileScope.current();
        ProfileScope scope = profiled != null ? profiled : ProfileScope.openRequestTimes();
        long readBefore = scope.requestNanos();
        long start = System.nanoTime();
        //since a projection index exists - we need to transform an assignment to a document with the projection mapping
        AssignmentsQueryResult result;
        try {
            result = super.toQuery(numResults);
            // the rows' own cursor, not the query's latest: a second run of it writes the same documents
            result.setCursorId(this.context.getCursorId());
        } finally {
            if (profiled == null) {
                scope.close();
            }
        }
        long read = scope.requestNanos() - readBefore;
        if (result.getAssignments().isEmpty()) {
            drain.read(numResults, result);
            progress.time(result.getQueryId(), read, System.nanoTime() - start - read, 0);
            return result;
        }

        //transform assignments results to projection document
        DataTransformerContext<List<ProjectionAssignment>> context = transformer().transform(result, GraphDataLoader.Directive.INSERT);
        //load bulk requests
        Tuple2<Response, BulkRequestBuilder> bulk = LoadUtils.load(resolver, this.context.getClient(), (DataTransformerContext) context, IndexRequest.OpType.INDEX);
        long writeStart = System.nanoTime();
        //the position first: another engine task checks its reading against every row that may be written
        drain.read(numResults, result);
        //submit bulk request
        bulks.send(bulk._2(), bulk._1());
        progress.time(result.getQueryId(), read, writeStart - start - read, System.nanoTime() - writeStart);
        return result;
    }

    // private region
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(IndexProjectionCursor.class);
    private PartitionResolver.StaticPartitionResolver resolver;
    private ProjectionTransformer transformer;
    private final ProjectionProgressRegistry progress;
    private final ParallelBulks bulks;
    // the causes of refused documents a record names at most; the log has the refusal of every document
    private static final int MAX_REFUSALS = 10;
    private final Map<String, FuseError> refusals = new LinkedHashMap<>();
    private volatile Drain drain;
    private final java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean ended;

}
