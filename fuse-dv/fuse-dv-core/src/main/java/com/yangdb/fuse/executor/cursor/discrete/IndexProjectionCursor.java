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

import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.*;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.projection.ProjectionAssignment;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.AssignmentsProjectionResult;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.model.results.LoadResponse.LoadResponseImpl;
import javaslang.Tuple2;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.index.IndexRequest;

import java.util.Collections;
import java.util.List;

import com.yangdb.fuse.executor.projection.ProjectionIndex;
import static com.yangdb.fuse.model.results.AssignmentsQueryResult.Builder.instance;
import static com.yangdb.fuse.model.results.LoadResponse.buildAssignment;

/**
 * this cursor will create a new Index which is the query result projection and populate this index with the query results as the arrive
 */
public class IndexProjectionCursor extends PathsTraversalCursor {

    public static class Factory implements CursorFactory {
        public Factory() {
            this(new ProjectionProgressRegistry());
        }

        public Factory(ProjectionProgressRegistry progress) {
            this.progress = progress;
        }

        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new IndexProjectionCursor((TraversalCursorContext) context, progress);
        }
        //endregion

        private final ProjectionProgressRegistry progress;
    }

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
    public IndexProjectionCursor(TraversalCursorContext context) {
        this(context, new ProjectionProgressRegistry());
    }

    public IndexProjectionCursor(TraversalCursorContext context, ProjectionProgressRegistry progress) {
        super(context);
        this.progress = progress;
        withRelationshipEndStubs();
    }

    /**
     * The transformer, created on the first page: it numbers the rows (rowId) from one past the highest rowId already
     * saved for this query, so a second projection cursor on the same query continues the numbering.
     */
    private ProjectionTransformer transformer() {
        if (transformer == null) {
            // the ontology's own saved-results index, created with its mapping on the first save (ROADMAP F22.3)
            resolver = new PartitionResolver.StaticPartitionResolver(ProjectionIndex.ensure(this.context.getClient(), context.getOntology()));
            long firstRow = ProjectionReader.nextRowId(this.context.getClient(), context.getQueryResource().getQueryMetadata().getId());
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
                .withCursorId(context.getQueryResource().getCurrentCursorId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime());

        final String queryId = context.getQueryResource().getQueryMetadata().getId();
        if (async() && progress.get(queryId).map(p -> p.getState() == ProjectionProgress.State.running).orElse(false)) {
            // a drain of this query is already running: report it, never start a second one
            return builder.build();
        }
        progress.start(queryId);
        // busy from now, also while the drain waits for a pool thread: no client call marks the query as used
        drains.incrementAndGet();
        if (async()) {
            try {
                progress.executor().submit(() -> drain(queryId, numResults));
            } catch (RuntimeException e) { // the pool refused it (shut down)
                drains.decrementAndGet();
                progress.failed(queryId, e);
            }
        } else {
            drain(queryId, numResults);
        }

        return builder.build();
    }

    /** true while a drain is queued or running: its query must not expire under it (Q70) */
    @Override
    public boolean isBusy() {
        return drains.get() > 0;
    }

    private boolean async() {
        return context.getCursorRequest() instanceof ProjectionCursorRequest
                && ((ProjectionCursorRequest) context.getCursorRequest()).isAsync();
    }

    /** pages through the query, saving each page, until it is empty; progress is updated after every bulk write */
    private void drain(String queryId, int numResults) {
        try {
            boolean empty;
            do {
                empty = super.getNextResults(numResults).getAssignments().isEmpty();
            } while (!empty);
            progress.done(queryId);
        } catch (RuntimeException | Error e) { // never let a failure kill the pool thread
            progress.failed(queryId, e);
            if (!async()) {
                throw e;
            }
            // nobody gets this error back but the progress record: the whole of it, with its causes, goes to the log
            LOGGER.warn("projection of query {} failed", queryId, e);
        } finally {
            drains.decrementAndGet();
        }
    }

    protected AssignmentsQueryResult toQuery(int numResults) {
        // the page's searches are timed by the call's profile when it has one, else by a scope of the page's own (a
        // null check per element, no ids kept): the read time is what they took, the engine time the rest (F3's hooks)
        ProfileScope profiled = ProfileScope.current();
        ProfileScope scope = profiled != null ? profiled : ProfileScope.openRequestTimes(ProfileScope.PAGE);
        long readBefore = scope.requestNanos();
        long start = System.nanoTime();
        //since a projection index exists - we need to transform an assignment to a document with the projection mapping
        AssignmentsQueryResult result;
        try {
            result = super.toQuery(numResults);
        } finally {
            if (profiled == null) {
                scope.close();
            }
        }
        long read = scope.requestNanos() - readBefore;
        //transform assignments results to projection document
        AssignmentsProjectionResult projectionResult = new AssignmentsProjectionResult();
        projectionResult.setPattern(result.getPattern());
        projectionResult.setQueryId(result.getQueryId());
        projectionResult.setCursorId(result.getCursorId());
        projectionResult.setTimestamp(result.getTimestamp());

        if(result.getAssignments().isEmpty()) {
            progress.time(result.getQueryId(), read, System.nanoTime() - start - read, 0);
            projectionResult.setAssignments(Collections.emptyList());
            return projectionResult;
        }

        DataTransformerContext<List<ProjectionAssignment>> context = transformer().transform(result, GraphDataLoader.Directive.INSERT);
        //load bulk requests
        Tuple2<Response, BulkRequestBuilder> bulk = LoadUtils.load(resolver, this.context.getClient(), (DataTransformerContext) context, IndexRequest.OpType.INDEX);
        long writeStart = System.nanoTime();
        //submit bulk request
        LoadUtils.submit(bulk._2(), bulk._1());
        progress.time(result.getQueryId(), read, writeStart - start - read, System.nanoTime() - writeStart);
        LoadResponse<String, FuseError> load = new LoadResponseImpl().response(context.getTransformationResponse()).response(bulk._1());
        // count the bulk write's own response only: the transformation's response lists every document as well,
        // so summing all of load.getResponses() would count each saved row twice
        progress.page(result.getQueryId(), bulk._1().getSuccesses().size(), bulk._1().getFailures().size());
        //report back the projection results
        projectionResult.setAssignments(Collections.singletonList(buildAssignment(load)));
        return projectionResult;
    }

    // private region
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(IndexProjectionCursor.class);
    private PartitionResolver.StaticPartitionResolver resolver;
    private ProjectionTransformer transformer;
    private final ProjectionProgressRegistry progress;
    // drains queued or running: counted, so one ending never clears another's (two calls racing past the running check)
    private final java.util.concurrent.atomic.AtomicInteger drains = new java.util.concurrent.atomic.AtomicInteger();

}
