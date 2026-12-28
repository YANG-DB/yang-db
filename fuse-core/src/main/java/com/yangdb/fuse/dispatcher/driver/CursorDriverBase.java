package com.yangdb.fuse.dispatcher.driver;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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



import com.codahale.metrics.MetricRegistry;
import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateForwardOnlyPathTraversalCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateSubgraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import javaslang.collection.Stream;

import java.util.Collections;
import java.util.Optional;

/**
 * Created by Roman on 12/15/2017.
 */
public abstract class CursorDriverBase implements CursorDriver {
    public static final String CONTEXT = "context";
    //region Constructors
    @Inject
    public CursorDriverBase(MetricRegistry registry, ResourceStore resourceStore, AppUrlSupplier urlSupplier) {
        this.registry = registry;
        this.resourceStore = resourceStore;
        this.urlSupplier = urlSupplier;

    }
    //endregion

    //region CursorDriver Implementation
    @Override
    public Optional<CursorResourceInfo> create(String queryId, CreateCursorRequest cursorRequest) {
        return create(queryId, cursorRequest, Optional.empty());
    }

    /** @param outerCursorId the id of the outer query's cursor, which an inner query's cursor has too */
    private Optional<CursorResourceInfo> create(String queryId, CreateCursorRequest cursorRequest, Optional<String> outerCursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
                //Q47: 404 with the reason (it was a NullPointerException, so 500)
                return Optional.of(new CursorResourceInfo().error(
                        new FuseError.NotFound(Query.class.getSimpleName(), "query " + queryId + " not found: it never existed, was deleted or has expired; post the query again")));
        }
        if (queryResource.get().isRestored() && !queryResource.get().hasExecutionPlan()) {
            //Q46: read back without its plan (saved before F35.3b, or a plan that isn't saved), a cursor would be built on an empty plan
            return Optional.of(new CursorResourceInfo().error(
                    new FuseError.Conflict(Query.class.getSimpleName(), "the plan of query " + queryId
                            + " is not available after a restart or on another engine task; post the query again to run it")));
        }
        Optional<FuseError> refusal = cursorRefusal(queryResource.get().getAsgQuery(), cursorRequest);
        if (refusal.isPresent()) {
            //F2.2: also when the cursor is asked for after the query is stored
            return Optional.of(new CursorResourceInfo().error(refusal.get()));
        }
        final boolean continues = !outerCursorId.isPresent() && continues(queryResource.get(), cursorRequest);
        //outer query cursor id
        String cursorId = outerCursorId.orElseGet(() -> continues || queryResource.get().isRestored() ?
                queryResource.get().getNextSharedCursorId() : queryResource.get().getNextCursorId());
        //inner cursors for inner queries
        createInnerCursor(queryResource.get(), cursorRequest, cursorId);
        final CursorResource resource;
        try {
            resource = this.createResource(queryResource.get(), cursorId, cursorRequest);
        } catch (FuseError.FuseErrorException e) {
            //F29: a cursor request the engine refuses (a bad neighbourhood request) is the caller's error: 400
            if (e.getError() instanceof FuseError.Refusal) {
                return Optional.of(new CursorResourceInfo().error(e.getError()));
            }
            throw e;
        }
        if (continues) {
            PointInTimes.get(PointInTimes.cursorContext(queryId, cursorId)).ifPresent(pointInTime -> resource.withPosition(
                    CursorPosition.start(pointInTime.getId(), queryResource.get().getQueryMetadata().getCreationTime())));
        }
        //F35.3b: a query read back with its plan is kept in this engine task, so the new cursor's iterator is found again
        if (queryResource.get().isRestored()) {
            this.resourceStore.keepQueryResource(queryResource.get());
        }
        this.resourceStore.addCursorResource(queryId, resource);

        return Optional.of(new CursorResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId),
                cursorId,
                cursorRequest,
                urlSupplier.pageStoreUrl(queryId, cursorId)));
    }

    /**
     * F2.2: the cursors built on the paths cursor, the only one that maps a variable-length relationship's levels to
     * their {@code <relTag>_r<i>} / {@code <relTag>_n<i>} tags. Exact classes: a subclass is a different cursor.
     */
    private static final java.util.Set<Class<?>> VARIABLE_LENGTH_CURSORS = new java.util.HashSet<>(java.util.Arrays.asList(
            CreatePathsCursorRequest.class, CreateForwardOnlyPathTraversalCursorRequest.class,
            CreateGraphCursorRequest.class, CreateCsvCursorRequest.class, CountCursorRequest.class));

    /** F2.2: why another cursor is refused with a variable-length relationship */
    public static final String CURSOR_WITH_VARIABLE_LENGTH = " cursor is not supported with variable-length "
            + "relationships [:T*n..m]: use the paths, forwardPaths, graph, csv or count cursor.";

    /** F18: the cursors that answer an aggregate with its table; another one would return the matches or count them */
    private static final java.util.Set<Class<?>> AGGREGATE_CURSORS = new java.util.HashSet<>(java.util.Arrays.asList(
            CreatePathsCursorRequest.class, CreateForwardOnlyPathTraversalCursorRequest.class));

    /** a refusal (400) when the cursor can't answer the query: see the two sets of cursors above */
    public static Optional<FuseError> cursorRefusal(AsgQuery query, CreateCursorRequest cursorRequest) {
        if (query != null && query.getAggregation() != null && cursorRequest != null
                && !AGGREGATE_CURSORS.contains(cursorRequest.getClass())) {
            return Optional.of(new FuseError.Refusal("Unsupported Cypher RETURN", "the " + cursorRequest.getCursorType()
                    + " cursor is not supported with an aggregate in RETURN: use the paths or forwardPaths cursor"));
        }
        return variableLengthRefusal(query, cursorRequest);
    }

    /** F2.2: a refusal (400) when the query has a variable-length relationship and the cursor can't read its levels */
    private static Optional<FuseError> variableLengthRefusal(AsgQuery query, CreateCursorRequest cursorRequest) {
        if (query == null || query.getVariableLength() == null || cursorRequest == null
                || VARIABLE_LENGTH_CURSORS.contains(cursorRequest.getClass())) {
            return Optional.empty();
        }
        return Optional.of(new FuseError.Refusal("Unsupported Cypher pattern",
                "the " + cursorRequest.getCursorType() + CURSOR_WITH_VARIABLE_LENGTH));
    }

    /**
     * F35.3b: the cursors that continue on another engine task: each page is the next rows, so reading the pages
     * returned so far again leads to where the cursor was. A projection returns no rows: it runs again from its first,
     * and saves them under the same ids. A graph cursor's page is the whole graph so far. Exact classes, as above.
     */
    private static final java.util.Set<Class<?>> CONTINUING_CURSORS = new java.util.HashSet<>(java.util.Arrays.asList(
            CreatePathsCursorRequest.class, CreateForwardOnlyPathTraversalCursorRequest.class,
            CreateCsvCursorRequest.class, CreateSubgraphCursorRequest.class, ProjectionCursorRequest.class));

    /** F35.3b: another engine task can go on with the cursor: it reads one Point in Time, of a query saved whole */
    private boolean continues(QueryResource query, CreateCursorRequest cursorRequest) {
        //F18: the groups of an aggregate are in this task's memory
        return isConsistent(cursorRequest) && mayContinue(cursorRequest)
                && (query.getAsgQuery() == null || query.getAsgQuery().getAggregation() == null)
                && !query.getInnerQueryResources().iterator().hasNext();
    }

    /** also asked before a saved cursor is taken over: a later version may save the position of other cursors */
    static boolean mayContinue(CreateCursorRequest cursorRequest) {
        return CONTINUING_CURSORS.contains(cursorRequest.getClass());
    }

    /** the cursor reads one Point in Time for all its searches and pages */
    protected boolean isConsistent(CreateCursorRequest cursorRequest) {
        return Boolean.TRUE.equals(cursorRequest.getConsistent());
    }

    private void createInnerCursor(QueryResource query, CreateCursorRequest cursorRequest, String cursorId) {
        Iterable<QueryResource> innerQueryResources = query.getInnerQueryResources();
        innerQueryResources.forEach(innerQuery->{
            create(innerQuery.getQueryMetadata().getId(), cursorRequest, Optional.of(cursorId));
        });
    }

    @Override
    public Optional<StoreResourceInfo> getInfo(String queryId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Iterable<String> resourceUrls = Stream.ofAll(queryResource.get().getCursorResources())
                .sortBy(CursorResource::getTimeCreated)
                .map(CursorResource::getCursorId)
                .map(cursorId -> this.urlSupplier.resourceUrl(queryId, cursorId))
                .toJavaList();

        return Optional.of(new StoreResourceInfo(this.urlSupplier.cursorStoreUrl(queryId),queryId, resourceUrls));
    }

    @Override
    public Optional<CursorResourceInfo> getInfo(String queryId, String cursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = this.resourceStore.getCursorResource(queryId, cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }

        //F35.3a: a cursor read back from the system index has no profile, and its last page is its newest saved one
        final String currentPageId = cursorResource.get().isRestored() ?
                Stream.ofAll(resourceStore.getPageResources(queryId, cursorId)).map(PageResource::getPageId).lastOption().getOrElse("0") :
                cursorResource.get().getCurrentPageId();
        return Optional.of(new CursorResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId),
                cursorId,
                cursorResource.get().getCursorRequest(),
                cursorResource.get().getProfileInfo() == null ? null :
                        cursorResource.get().getProfileInfo().infoData(cursorResource.get().getCursorRequest()),
                urlSupplier.pageStoreUrl(queryId, cursorId),
                resourceStore.getPageResource(queryId,cursorId,currentPageId).isPresent() ?
                        Collections.singletonList(
                                pageDriver.getInfo(queryId,cursorId,currentPageId).get()) :
                        Collections.EMPTY_LIST
                ).withState(cursorResource.get().getState()));
    }


    @Override
    public Optional<Boolean> delete(String queryId, String cursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }
        //try delete inner cursors
        queryResource.get().getInnerQueryResources().forEach(inner->delete(inner.getQueryMetadata().getId(),cursorId));
        Optional<CursorResource> cursorResource = this.resourceStore.getCursorResource(queryId, cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }
        //its Point in Time, while its saved copy still says that this engine task holds it (F35.3b)
        PointInTimes.release(PointInTimes.cursorContext(queryId, cursorId));
        //remove any existing underlying open scrolls (a cursor read back from the system index has none)
        cursorResource.get().clearScrolls();
        //delete outer cursor
        queryResource.get().deleteCursorResource(cursorId);
        //and its saved copy and pages (F35.3a), so it isn't listed again after a restart
        resourceStore.deleteCursorResource(queryId, cursorId);
        return Optional.of(true);
    }


    //endregion

    //region Protected Abstract Methods
    protected abstract CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest);
    //endregion

    //region Fields
    protected PageDriver pageDriver;
    protected MetricRegistry registry;
    protected ResourceStore resourceStore;
    protected AppUrlSupplier urlSupplier;
    //endregion
}
