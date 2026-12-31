package com.yangdb.fuse.dispatcher.driver;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2018 yangdb   ------ www.yangdb.org ------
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

import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.query.JsonQueryTransformerFactory;
import com.yangdb.fuse.dispatcher.query.QueryTransformer;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceOwner;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.utils.GraphApiUtils;
import com.yangdb.fuse.dispatcher.validation.QueryValidator;
import com.yangdb.fuse.model.asgQuery.AsgCompositeQuery;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.planTree.PlanNode;
import com.yangdb.fuse.model.query.ParameterizedQuery;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.constraint.NamedParameter;
import com.yangdb.fuse.model.query.properties.constraint.ParameterizedConstraint;
import com.yangdb.fuse.model.query.properties.constraint.QueryNamedParameter;
import com.yangdb.fuse.model.resourceInfo.*;
import com.yangdb.fuse.model.results.AssignmentUtils;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.transport.*;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.*;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import javaslang.collection.Stream;
import javaslang.control.Option;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.dispatcher.cursor.CursorFactory.request;
import static com.yangdb.fuse.dispatcher.utils.GraphApiUtils.findPathQuery;
import static com.yangdb.fuse.model.Utils.getOrCreateId;
import static com.yangdb.fuse.model.asgQuery.AsgCompositeQuery.hasInnerQuery;
import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.QueryType.parameterized;
import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.*;
import static java.util.Collections.EMPTY_LIST;

/**
 * Created by Roman on 12/15/2017.
 */
public abstract class QueryDriverBase implements QueryDriver {
    //region Constructors
    @Inject
    public QueryDriverBase(
            CursorDriver cursorDriver,
            PageDriver pageDriver,
            QueryTransformer<Query, AsgQuery> queryTransformer,
            JsonQueryTransformerFactory transformerFactory,
            QueryValidator<AsgQuery> queryValidator,
            ResourceStore resourceStore,
            AppUrlSupplier urlSupplier) {
        this.cursorDriver = cursorDriver;
        this.pageDriver = pageDriver;
        this.queryTransformer = queryTransformer;
        this.transformerFactory = transformerFactory;
        this.queryValidator = queryValidator;
        this.resourceStore = resourceStore;
        this.urlSupplier = urlSupplier;
    }
    //endregion

    //region QueryDriver Implementation
    @Override
    @Deprecated()
    public Optional<QueryResourceInfo> createAndFetch(CreateQueryRequest request) {
        return create(request);
    }

    @Override
    public Optional<Object> run(Query query, int pageSize, String cursorType) {
        String id = UUID.randomUUID().toString();
        try {
            CreateQueryRequest queryRequest = new CreateQueryRequest(id, id, query,
                    request(query.getOnt(),cursorType,new CreatePageRequest(pageSize)));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } catch (Throwable e) {
            // Q48: the error itself, so the answer is an HTTP error; inside a QueryResourceInfo it went out as 2xx
            return Optional.of(new FuseError(Query.class.getSimpleName(), "failed building the cursor request "
                    + cursorType + ": " + e));
        } finally {
            //remove stateless query
//            delete(id);
        }

    }

    @Override
    public Optional<Object> runCypher(String cypher, String ontology, int pageSize, String cursorType) {
        return run(cypher, TYPE_CYPHERQL, ontology, pageSize, cursorType);
    }

    @Override
    public Optional<Object> run(String query, String type, String ontology, int pageSize, String cursorType) {
        String id = UUID.randomUUID().toString();
        try {
            CreateJsonQueryRequest queryRequest = new CreateJsonQueryRequest(id, id, type, query, ontology,
                    request(ontology,cursorType,new CreatePageRequest(pageSize)));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } catch (Throwable e) {
            // Q48: the error itself, so the answer is an HTTP error; inside a QueryResourceInfo it went out as 2xx
            return Optional.of(new FuseError(Query.class.getSimpleName(), "failed building the cursor request "
                    + cursorType + ": " + e));

        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> runSparql(String sparql, String ontology, int pageSize, String cursorType) {
        String id = UUID.randomUUID().toString();
        try {
            CreateJsonQueryRequest queryRequest = new CreateJsonQueryRequest(id, id, TYPE_SPARQL, sparql, ontology,
                    new LogicalGraphCursorRequest(ontology,new CreatePageRequest()));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> runCypher(String cypher, String ontology) {
        String id = UUID.randomUUID().toString();
        try {
            CreateJsonQueryRequest queryRequest = new CreateJsonQueryRequest(id, id, TYPE_CYPHERQL, cypher, ontology,
                    new LogicalGraphCursorRequest(ontology,new CreatePageRequest()));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> findPath(String ontology, String sourceEntity, String sourceId, String targetEntity,String targetId, String relationType, int maxHops) {
        String id = UUID.randomUUID().toString();
        try {
            Query pathQuery = findPathQuery(ontology, sourceEntity, sourceId, targetEntity, targetId, relationType, maxHops);
            CreateQueryRequest queryRequest = new CreateQueryRequest(id,
                    id,
                    pathQuery,
                    new LogicalGraphCursorRequest(ontology,new CreatePageRequest()));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } catch (Throwable e) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), "failed building the findPath query request ")));
        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> getVertex(String ontology, String type, String vertexId) {
        String id = UUID.randomUUID().toString();
        try {
            Query getVertex = GraphApiUtils.getVertex(ontology,type,vertexId);
            CreateQueryRequest queryRequest = new CreateQueryRequest(id,
                    id,
                    getVertex,
                    new LogicalGraphCursorRequest(ontology,new CreatePageRequest()));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } catch (Throwable e) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), "failed building the findPath query request ")));
        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> getNeighbors(String ontology, String type, String vertexId) {
        String id = UUID.randomUUID().toString();
        try {
            Query getVertex = GraphApiUtils.getNeighbors(ontology,type,vertexId);
            CreateQueryRequest queryRequest = new CreateQueryRequest(id,
                    id,
                    getVertex,
                    new LogicalGraphCursorRequest(ontology,new CreatePageRequest()));
            Optional<QueryResourceInfo> resourceInfo = create(queryRequest);
            if (!resourceInfo.isPresent())
                return Optional.empty();

            if (resourceInfo.get().getError() != null)
                return Optional.of(resourceInfo.get().getError());

            return Optional.of(resourceInfo.get());
        } catch (Throwable e) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), "failed building the findPath query request ")));
        } finally {
            //remove stateless query
//            delete(id);
        }
    }

    @Override
    public Optional<Object> profile(String queryId) {
        if (!resourceStore.getQueryResource(queryId).isPresent())
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(),
                            "Query with id[" + queryId + "] not found in store")));
        //get query resource
        QueryResource queryResource = resourceStore.getQueryResource(queryId).get();
        //activate profile flag
        queryResource.getRequest().getCreateCursorRequest().withProfile(true);
        //execute query
        final FuseError failed = this.getQueryResourceInfo(queryResource.getRequest(), this.getInfo(queryId)).get().getError();
        //a failed run has no profile; one that ran out of its budget has
        if (failed != null && !(failed instanceof FuseError.Unprocessable))
            throw new FuseError.FuseErrorException(failed.getErrorDescription(), failed);

        if(this.getInfo(queryId).get().getError()!=null)
            return Optional.of(this.getInfo(queryId).get().getError());

        if(this.getInfo(queryId).get().getCursorResourceInfos().isEmpty())
            return Optional.empty();

        if (this.getInfo(queryId).get().getCursorResourceInfos().get(0).getProfileInfo().isEmpty())
            return Optional.of("Profile Information Was Not Generated  -  Check Logs for Additional Information");

        //return only the profiling info
        return Optional.of(this.getInfo(queryId).get().getCursorResourceInfos().get(0).getProfileInfo());

    }

    @Override
    public Optional<Object> getNextPageData(String queryId, Optional<String> cursorId, int pageSize, boolean deleteCurrentPage) {
        try {
            if (!resourceStore.getQueryResource(queryId).isPresent())
                // Q55: an unknown query is 404, as on the cursor routes (Q47)
                return Optional.of(new QueryResourceInfo().error(
                        new FuseError.NotFound(Query.class.getSimpleName(),
                                "Query with id[" + queryId + "] not found in store")));

            QueryResource queryResource = resourceStore.getQueryResource(queryId).get();
            final String cursorID = cursorId.orElse(queryResource.getCurrentCursorId());
            final Optional<PageResourceInfo> info;
            ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.EXECUTE);
            try {
                info = pageDriver.create(queryId, cursorID, pageSize);
            } finally {
                ProfileScope.exitPhase(outside);
            }
            if (!info.isPresent() && !resourceStore.getCursorResource(queryId, cursorID).isPresent())
                // F12 P4: no page because the query has no such cursor: 404, not 500 (a saved cursor is still found here)
                return Optional.of(new QueryResourceInfo().error(
                        new FuseError.NotFound(Query.class.getSimpleName(),
                                "Cursor with id[" + cursorID + "] of query[" + queryId + "] not found in store")));
            if (!info.isPresent())
                return Optional.of(new QueryResourceInfo().error(
                        new FuseError(Query.class.getSimpleName(), "failed fetching next page for query " + queryId)));

            final PageResourceInfo pageResourceInfo = info.get();

            if (deleteCurrentPage) {
                final String priorPageId = resourceStore.getCursorResource(queryId, cursorID).get().getPriorPageId();
                pageDriver.delete(queryId, cursorID, priorPageId);
            }
            return rows(queryId, cursorID, pageResourceInfo.getResourceId());
        } catch (CursorInterruptedException err) {
            // Q55: a cursor read back without its iterator is 409, as on the page route (F35.3a)
            final FuseError.Conflict conflict = new FuseError.Conflict(Query.class.getSimpleName(), err.getMessage());
            conflict.setRetryAfterSeconds(err.getRetryAfterSeconds());
            return Optional.of(new QueryResourceInfo().error(conflict));
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(pageError(err)));
        }
    }

    /**
     * the error of a failed page, the same for the first and a later one (Q55): a traversal budget that ran out
     * ({@code onBreach: fail}) is a refusal (422) naming the budget and the hop (Q53); an error that says what it is,
     * such as a missing index (400) or a failed cursor (500), is kept (Q87)
     */
    private static FuseError pageError(Exception err) {
        BudgetExceededException refused = BudgetExceededException.in(err);
        if (refused != null) {
            return new FuseError.Unprocessable(BUDGET_EXCEEDED, refused.getMessage(), refused.getBreach());
        }
        return err instanceof FuseError.FuseErrorException ? ((FuseError.FuseErrorException) err).getError()
                : new FuseError(Query.class.getSimpleName(), err);
    }

    /**
     * internal api
     *
     * @param request
     * @param metadata
     * @param query
     * @return
     */
    private Optional<QueryResourceInfo> create(CreateQueryRequest request, QueryMetadata metadata, Query query) {
        try {
            refuseAnotherCallersId(metadata.getId());
            AsgQuery asgQuery = transform(query);
            asgQuery = rewrite(asgQuery);

            ValidationResult validationResult = this.queryValidator.validate(asgQuery);

            if (!validationResult.valid()) {
                return Optional.of(new QueryResourceInfo().error(refusal(validationResult)));
            }

            //create inner query
            final List<QueryResource> innerQuery = compositeQuery(request, metadata, asgQuery);
            //outer most query resource
            this.store(createResource(request, query, asgQuery, metadata)
                    .withInnerQueryResources(innerQuery));

            return Optional.of(new QueryResourceInfo(
                    metadata.getType(),
                    urlSupplier.resourceUrl(metadata.getId()),
                    metadata.getId(),
                    urlSupplier.cursorStoreUrl(metadata.getId()))
                    .withInnerQueryResources(getQueryResourceInfos(innerQuery)));
        } catch (FuseError.FuseErrorException err) {
            // F12 P4: keep the error's kind, so an unknown entity or relationship type is a refusal (400), as in Cypher
            return Optional.of(new QueryResourceInfo().error(err.getError()));
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(),err)));
        }
    }

    /**
     * Q120: an id that another caller's query has is refused (409): the new query would replace that one, and its
     * creator would read the new query's rows. Not checked when authentication is off
     */
    private void refuseAnotherCallersId(String queryId) {
        final String caller = ResourceOwner.current();
        if (caller != null && this.resourceStore.isOwnedByAnother(queryId, caller)) {
            throw new FuseError.FuseErrorException(new FuseError.Conflict(Query.class.getSimpleName(),
                    "The query id[" + queryId + "] is taken by another caller: use another id"));
        }
    }

    private void store(QueryResource query) {
        this.resourceStore.addQueryResource(query.withOwner(ResourceOwner.current()));
    }

    /**
     * reads a page's rows; when the call is profiled (F3), also tells the profile which query, cursor and page it ran
     * and the plan its steps follow
     */
    private Optional<Object> rows(String queryId, String cursorId, String pageId) {
        ProfileScope scope = ProfileScope.current();
        if (scope != null) {
            Optional<QueryResource> resource = resourceStore.getQueryResource(queryId);
            scope.attach(queryId, cursorId, pageId, resource.isPresent() ? resource.get().getExecutionPlan() : null);
        }
        ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.ROWS);
        try {
            return pageDriver.getData(queryId, cursorId, pageId);
        } finally {
            ProfileScope.exitPhase(outside);
        }
    }

    private List<QueryResourceInfo> getQueryResourceInfos(List<QueryResource> innerQuery) {
        return innerQuery.stream().map(qr -> new QueryResourceInfo(
                qr.getQueryMetadata().getType(),
                urlSupplier.resourceUrl(qr.getQueryMetadata().getId()),
                qr.getQueryMetadata().getId(),
                urlSupplier.cursorStoreUrl(qr.getQueryMetadata().getId())))
                .collect(Collectors.toList());
    }

    /**
     * add inner query to repository with related parent query name
     *
     * @param request
     * @param metadata
     * @param outer
     */
    private List<QueryResource> compositeQuery(CreateQueryRequestMetadata request, QueryMetadata metadata, AsgQuery outer) {
        if (hasInnerQuery(outer)) {
            List<QueryResource> resources = ((AsgCompositeQuery) outer).getQueryChain().stream()
                    .map(inner -> getQueryResource(request, metadata.clone(), inner))
                    .collect(Collectors.toList());

            //unable to run plan search with QueryNamedParams due to DiscreteElementReduceController attempting to count elements...
            // this change is done only for the outer parameterized query
            metadata.setType(parameterized);
            metadata.setSearchPlan(false);
            return resources;
        }
        return Collections.emptyList();
    }

    /**
     * currently support only one level inner query hierarchy
     *
     * @param request
     * @param metadata
     * @param inner
     * @return
     */
    private QueryResource getQueryResource(CreateQueryRequestMetadata request, QueryMetadata metadata, AsgQuery inner) {
        ValidationResult validate = this.queryValidator.validate(inner);
        if (!validate.valid()) {
            throw new FuseError.FuseErrorException(refusal(validate));
        }
        //inner recursive query hierarchy - only one level hierarchy allowed
//        final List<QueryResource> innerQuery = compositeQuery(request, metadata, outer);

        refuseAnotherCallersId(metadata.getId() + "->" + inner.getName());
        Query query = inner.getOrigin();
        final QueryResource resource = createResource(
                new CreateQueryRequest(request.getId() + "->" + inner.getName(),
                        request.getName() + "->" + inner.getName(), query)
                , query
                , inner
                , new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile,
                        metadata.getId() + "->" + inner.getName(),
                        metadata.getName() + "->" + inner.getName(),
                        metadata.isSearchPlan(),
                        metadata.getCreationTime(),
                        metadata.getTtl()));
        this.store(resource);
        return resource;
        //return query resource
    }


    /**
     * internal api
     *
     * @param request
     * @param metadata
     * @return
     */
    protected Optional<QueryResourceInfo> create(CreateJsonQueryRequest request, QueryMetadata metadata) {
        try {
            refuseAnotherCallersId(metadata.getId());
            QueryInfo<String> queryInfo = new QueryInfo<>(request.getQuery(), request.getName(), request.getType(), request.getOntology())
                    .parameters(request.getParameters());
            AsgQuery asgQuery = transform(queryInfo);
            Optional<FuseError> refusal = CursorDriverBase.cursorRefusal(asgQuery, request.getCreateCursorRequest());
            if (refusal.isPresent()) {
                // F2.2, F18: refused before anything is stored
                throw new FuseError.FuseErrorException(refusal.get().getErrorCode(), refusal.get());
            }
            // F2.1: a shortestPath query runs as its first rung (fixed length k) that returns a row, capped at one row
            final boolean shortestPath = asgQuery.getShortestPath() != null;
            if (shortestPath) {
                asgQuery = AsgShortestPath.rung(transform(queryInfo), shortestPathLength(request, metadata, queryInfo, asgQuery));
            }
            asgQuery.setName(metadata.getName());
            asgQuery.setOnt(request.getOntology());
            //rewrite query
            asgQuery = rewrite(asgQuery);


            ValidationResult validationResult = validateAsgQuery(asgQuery);
            if (!validationResult.valid()) {
                return Optional.of(new QueryResourceInfo().error(refusal(validationResult)));
            }

            Query build = Query.Builder.instance()
//                    .withOnt(request.getOntology())
                    .withOnt(asgQuery.getOnt())
                    .withName(queryInfo.getQueryName())
                    .build();

            //create inner query
            final List<QueryResource> innerQuery = compositeQuery(request, metadata, asgQuery);

            //outer most query resource
            this.store(createResource(
                    new CreateQueryRequest(request.getId(),
                            request.getName(),
                            build,
                            request.getPlanTraceOptions(),
                            request.getCreateCursorRequest())
                    , build
                    , asgQuery
                    , metadata)
                    .withMaxRows(shortestPath ? 1 : -1)
                    .withInnerQueryResources(innerQuery));

            return Optional.of(new QueryResourceInfo(
                    metadata.getType(),
                    urlSupplier.resourceUrl(metadata.getId()),
                    metadata.getId(),
                    urlSupplier.cursorStoreUrl(metadata.getId()))
                    .withInnerQueryResources(getQueryResourceInfos(innerQuery)));
        } catch (FuseError.FuseErrorException err) {
            return Optional.of(new QueryResourceInfo().error(err.getError()));
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(),err)));
        }
    }

    /** F2.1: why the count cursor is refused with shortestPath() in 0.15.0, and what to use instead */
    /** Q53: the error code of a refused traversal budget */
    public static final String BUDGET_EXCEEDED = "traversal budget";

    public static final String COUNT_WITH_SHORTEST_PATH = "the count cursor is not supported with shortestPath(): "
            + "it would count every path of the shortest length between the matching ends, not the one shortest path "
            + "the query returns. Use the paths or csv cursor instead: they return the single shortest path (one row, "
            + "or none when there is no path within n). A count of 1 or 0 for shortestPath() may come in a later release.";

    /**
     * F2.1, the ladder (docs/revival/F2_PATHS.md section 2): runs the rungs k = 1..n-1 of a shortestPath query, each
     * the fixed chain of k hops, with a page of one row, and returns the first k that has a row. When none has, rung n
     * is the answer whether or not it has rows, so it is not run here.
     */
    protected int shortestPathLength(CreateJsonQueryRequest request, QueryMetadata metadata, QueryInfo<String> queryInfo,
                                     AsgQuery marked) {
        final CreateCursorRequest cursorRequest = request.getCreateCursorRequest();
        if (cursorRequest instanceof CountCursorRequest) {
            throw new FuseError.FuseErrorException("Unsupported Cypher pattern", new FuseError.Refusal("Unsupported Cypher pattern",
                    COUNT_WITH_SHORTEST_PATH));
        }
        if (cursorRequest instanceof ProjectionCursorRequest) {
            throw new FuseError.FuseErrorException("Unsupported Cypher pattern", new FuseError.Refusal("Unsupported Cypher pattern",
                    "the " + cursorRequest.getCursorType() + " cursor is not supported with shortestPath()"));
        }
        final int maxHops = marked.getShortestPath().getMaxHops();
        for (int k = 1; k < maxHops; k++) {
            if (shortestPathRungHasRow(request, metadata, queryInfo, k)) return k;
        }
        return maxHops;
    }

    private boolean shortestPathRungHasRow(CreateJsonQueryRequest request, QueryMetadata metadata, QueryInfo<String> queryInfo, int k) {
        final String probeId = metadata.getId() + "_shortestPath_" + k;
        // before the try: its finally deletes the probe
        refuseAnotherCallersId(probeId);
        try {
            AsgQuery rung = AsgShortestPath.rung(transform(queryInfo), k);
            rung.setName(metadata.getName());
            rung.setOnt(request.getOntology());
            rung = rewrite(rung);
            final ValidationResult validationResult = validateAsgQuery(rung);
            if (!validationResult.valid()) {
                throw new FuseError.FuseErrorException(refusal(validationResult));
            }
            final QueryMetadata probe = new QueryMetadata(metadata.getType(), metadata.getStorageType(), probeId,
                    metadata.getName(), metadata.isSearchPlan(), System.currentTimeMillis(), metadata.getTtl());
            final Query build = Query.Builder.instance().withOnt(rung.getOnt()).withName(queryInfo.getQueryName()).build();
            this.store(createResource(new CreateQueryRequest(probeId, request.getName(), build,
                    request.getPlanTraceOptions(), new CreatePathsCursorRequest()), build, rung, probe));
            final Optional<CursorResourceInfo> cursor = this.cursorDriver.create(probeId, new CreatePathsCursorRequest());
            if (!cursor.isPresent() || cursor.get().getError() != null) {
                throw new IllegalStateException(cursor.isPresent() ? cursor.get().getError().getErrorDescription() : "no cursor");
            }
            final Optional<PageResourceInfo> page = this.pageDriver.create(probeId, cursor.get().getResourceId(), 1);
            if (!page.isPresent()) throw new IllegalStateException("no page");
            return page.get().getActualPageSize() > 0;
        } catch (FuseError.FuseErrorException e) {
            final String described = "shortestPath() length " + k + ": " + e.getError().getErrorDescription();
            throw new FuseError.FuseErrorException(e.getError().getErrorCode(), e.getError() instanceof FuseError.Refusal
                    ? new FuseError.Refusal(e.getError().getErrorCode(), described)
                    : new FuseError(e.getError().getErrorCode(), described));
        } catch (RuntimeException e) {
            throw new FuseError.FuseErrorException("shortestPath", new FuseError("shortestPath",
                    "shortestPath() length " + k + ": " + e.getMessage()));
        } finally {
            delete(probeId);
        }
    }

    /** Q80: a query the validator refuses is the caller's error: the query and run routes answer 400 */
    private static FuseError refusal(ValidationResult invalid) {
        return new FuseError.Refusal(Query.class.getSimpleName(),
                invalid.getValidator() + ":" + Arrays.toString(Stream.ofAll(invalid.errors()).toJavaArray(String.class)));
    }

    protected ValidationResult validateAsgQuery(AsgQuery query) {
        return this.queryValidator.validate(query);
    }

    /**
     * Q18: checks a V1 query the way {@code /run} does (transform, rewrite, then validate), so a query that is valid
     * only once rewritten (a {@code RelUntyped} whose type the rewrite infers) passes, and a failure while
     * transforming or validating is reported as an invalid result with the message {@code /run} gives, not thrown.
     */
    public ValidationResult validateAndRewriteQuery(Query query) {
        try {
            return validateAsgQuery(rewrite(transform(query)));
        } catch (Exception err) {
            String message = err.getMessage() != null ? err.getMessage() : err.toString();
            return new ValidationResult(false, err.getClass().getSimpleName(), message);
        }
    }

    protected AsgQuery transform(Query query) {
        ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.TRANSLATE);
        try {
            return this.queryTransformer.transform(query);
        } finally {
            ProfileScope.exitPhase(outside);
        }
    }

    protected AsgQuery transform(QueryInfo<String> query) {
        ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.TRANSLATE);
        try {
            return this.transformerFactory.transform(query.getQueryType()).transform(query);
        } finally {
            ProfileScope.exitPhase(outside);
        }
    }

    @Override
    public Optional<QueryResourceInfo> create(CreateJsonQueryRequest request) {
        try {
            QueryMetadata metadata = getQueryMetadata(request);
            Optional<QueryResourceInfo> queryResourceInfo = this.create(request, metadata);
            return getQueryResourceInfo(request, queryResourceInfo);
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), err)));

        }
    }

    @Override
    public Optional<QueryResourceInfo> create(CreateQueryRequest request) {
        try {
            QueryMetadata metadata = getQueryMetadata(request);
            Optional<QueryResourceInfo> queryResourceInfo = this.create(request, metadata, request.getQuery());
            return getQueryResourceInfo(request, queryResourceInfo);
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(),
                            err)));

        }

    }

    protected Optional<QueryResourceInfo> getQueryResourceInfo(CreateQueryRequestMetadata request, Optional<QueryResourceInfo> queryResourceInfo) {
        if (!queryResourceInfo.isPresent() || queryResourceInfo.get().getError() != null) {
            if (queryResourceInfo.get().getError() != null) {
                return Optional.of(new QueryResourceInfo().error(queryResourceInfo.get().getError()));
            }
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), "Failed creating cursor resource from given request: \n" + request.toString())));
        }

        if (request.getCreateCursorRequest() == null) {
            return queryResourceInfo;
        }

        ProfileScope.Phase outside = ProfileScope.enterPhase(ProfileScope.Phase.EXECUTE);
        try {
            return fetchFirstPage(request, queryResourceInfo);
        } finally {
            ProfileScope.exitPhase(outside);
        }
    }

    /** creates the cursor and its first page, and reads the page's rows */
    private Optional<QueryResourceInfo> fetchFirstPage(CreateQueryRequestMetadata request, Optional<QueryResourceInfo> queryResourceInfo) {
        Optional<CursorResourceInfo> cursorResourceInfo = this.cursorDriver.create(queryResourceInfo.get().getResourceId(), request.getCreateCursorRequest());
        if (!cursorResourceInfo.isPresent()) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(), "Failed creating cursor resource from given request: \n" + request.toString())));
        }
        if (cursorResourceInfo.get().getError() instanceof FuseError.Refusal) {
            //F29: the cursor request was refused (400), say why instead of failing on the page
            return Optional.of(new QueryResourceInfo().error(cursorResourceInfo.get().getError()));
        }

        if (request.getCreateCursorRequest().getCreatePageRequest() == null) {
            return Optional.of(new QueryResourceInfo(
                    queryResourceInfo.get().getType(),
                    queryResourceInfo.get().getResourceUrl(),
                    queryResourceInfo.get().getResourceId(),
                    cursorResourceInfo.get().getPageStoreUrl(),
                    cursorResourceInfo.get()));
        }

        Optional<PageResourceInfo> pageResourceInfo;
        try {
            pageResourceInfo = this.pageDriver.create(
                    queryResourceInfo.get().getResourceId(),
                    cursorResourceInfo.get().getResourceId(),
                    request.getCreateCursorRequest().getCreatePageRequest().getPageSize());
        } catch (RuntimeException e) {
            return Optional.of(new QueryResourceInfo().error(pageError(e)));
        }

        if (!pageResourceInfo.isPresent()) {
            return Optional.of(
                    new QueryResourceInfo(
                            queryResourceInfo.get().getType(),
                            queryResourceInfo.get().getResourceUrl(),
                            queryResourceInfo.get().getResourceId(),
                            cursorResourceInfo.get().getPageStoreUrl(),
                            cursorResourceInfo.get()
                    ).error(
                            new FuseError(Query.class.getSimpleName(),
                                    "Failed creating page resource from given request: \n" + request.toString())));
        }

        cursorResourceInfo.get().setPageResourceInfos(Collections.singletonList(pageResourceInfo.get()));

        Optional<Object> pageDataResponse = rows(queryResourceInfo.get().getResourceId(),
                cursorResourceInfo.get().getResourceId(),
                pageResourceInfo.get().getResourceId());

        if (!pageDataResponse.isPresent()) {
            return Optional.of(
                    new QueryResourceInfo(
                            queryResourceInfo.get().getType(),
                            queryResourceInfo.get().getResourceUrl(),
                            queryResourceInfo.get().getResourceId(),
                            cursorResourceInfo.get().getPageStoreUrl(),
                            cursorResourceInfo.get()
                    ).error(new FuseError(Query.class.getSimpleName(), "Failed fetching page data from given request: \n" + request.toString())));
        }
        //populate data on page
        pageResourceInfo.get().setData(pageDataResponse.get());

        //handle parameterized query -> will eventually call this getQueryResourceInfo() method with the real parameterized concrete values
        Optional<QueryResourceInfo> resourceInfo = parameterizedQuery(request, queryResourceInfo);
        if (resourceInfo.isPresent()) {
            String innerQueryResourceId = queryResourceInfo.get().getInnerUrlResourceInfos().get(0).getResourceId();
            Optional<QueryResourceInfo> info = getInfo(innerQueryResourceId);
            resourceInfo.get().withInnerQueryResources(Collections.singletonList(info.get()));
            return resourceInfo;
        }

        return Optional.of(
                new QueryResourceInfo(
                        queryResourceInfo.get().getType(),
                        queryResourceInfo.get().getResourceUrl(),
                        queryResourceInfo.get().getResourceId(),
                        cursorResourceInfo.get().getPageStoreUrl(),
                        cursorResourceInfo.get()
                ));
    }

    /**
     * handle parameterized query ->
     * this will eventually call this create() method with the real parameterized concrete values
     *
     * @param request
     * @param queryResourceInfo
     * @return
     */
    private Optional<QueryResourceInfo> parameterizedQuery(CreateQueryRequestMetadata request, Optional<QueryResourceInfo> queryResourceInfo) {
        if (queryResourceInfo.get().getType() == QueryType.parameterized) {
            Optional<QueryResourceInfo> resourceInfo = call(new ExecuteStoredQueryRequest(
                    "call[" + request.getId() + "]",
                    request.getId(),
                    request.getCreateCursorRequest(),
                    extractInnerQueryParams(queryResourceInfo.get()),
                    Collections.emptyList()
            ));
            //return the called query call_[***] instead of the origin ***
            if (resourceInfo.isPresent()) {
                return resourceInfo;
            }
        }
        return Optional.empty();
    }

    protected QueryMetadata getQueryMetadata(CreateQueryRequestMetadata request) {
        String queryId = getOrCreateId(request.getId());
        return new QueryMetadata(request.getQueryType(), request.getStorageType(), queryId, request.getName(), request.isSearchPlan(), System.currentTimeMillis(), request.getTtl());
    }

    @Override
    public Optional<QueryResourceInfo> call(ExecuteStoredQueryRequest callRequest) {
        try {
            if (!resourceStore.getQueryResource(callRequest.getQuery().getName()).isPresent())
                return Optional.of(new QueryResourceInfo().error(
                        new FuseError(Query.class.getSimpleName(),
                                "Query with id[" + callRequest.getQuery().getName() + "] not found in store")));

            QueryResource queryResource = resourceStore.getQueryResource(callRequest.getQuery().getName()).get();
            final CreateQueryRequest storedRequest = queryResource.getRequest();

            //get cursor request - letting the calling request override the sored page request
            CreateCursorRequest cursorRequest = (callRequest.getCreateCursorRequest() != null
                    ? callRequest.getCreateCursorRequest()
                    : storedRequest.getCreateCursorRequest());

            //get page request - letting the calling request override the sored page request
            CreatePageRequest pageRequest = (callRequest.getPageCursorRequest() != null
                    ? callRequest.getPageCursorRequest()
                    : (storedRequest.getCreateCursorRequest() != null
                    ? storedRequest.getCreateCursorRequest().getCreatePageRequest()
                    : new CreatePageRequest()));

            //set pageSize attribute on PageCursorRequest using the given execution params
            callRequest.getExecutionParams().stream().filter(p -> p.getName().equals("pageSize")).findAny()
                    .ifPresent(v -> pageRequest.setPageSize((Integer) v.getValue()));

            //create the new volatile query
            Optional<QueryResourceInfo> info = create(new CreateQueryRequest(
                    callRequest.getId(),
                    callRequest.getName(),
                    new ParameterizedQuery(queryResource.getQuery(), callRequest.getParameters()),
                    callRequest.getPlanTraceOptions(),
                    cursorRequest.with(pageRequest)));
            //remove volatile query after execution returns result - should this be done right away since more pages can be requested ...
            //resourceStore.deleteQueryResource(callRequest.getId());
            return info;
        } catch (Exception err) {
            return Optional.of(new QueryResourceInfo().error(
                    new FuseError(Query.class.getSimpleName(),err)));
        }
    }

    @Override
    public Optional<StoreResourceInfo> getInfo() {
        Iterable<String> resourceUrls = Stream.ofAll(this.resourceStore.getQueryResources())
                .sortBy(queryResource -> queryResource.getQueryMetadata().getCreationTime())
                .map(queryResource -> queryResource.getQueryMetadata().getId())
                .map(this.urlSupplier::resourceUrl)
                .toJavaList();

        return Optional.of(new StoreResourceInfo(this.urlSupplier.queryStoreUrl(), null, resourceUrls));
    }

    @Override
    public Optional<QueryResourceInfo> getInfo(String queryId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        //composite query info
        QueryResource resource = queryResource.get();
        final List<QueryResourceInfo> collect = Stream.ofAll(resource.getInnerQueryResources())
                .map(qr ->
                        new QueryResourceInfo(
                                qr.getQueryMetadata().getType(),
                                urlSupplier.resourceUrl(
                                        qr.getQueryMetadata().getId()),
                                qr.getQueryMetadata().getId(),
                                urlSupplier.cursorStoreUrl(qr.getQueryMetadata().getId()),
                                //inner cursor resource
                                cursorDriver.getInfo(qr.getQueryMetadata().getId(), qr.getCurrentCursorId()).isPresent() ?
                                        Collections.singletonList(
                                                cursorDriver.getInfo(qr.getQueryMetadata().getId(), qr.getCurrentCursorId()).get())
                                        : EMPTY_LIST))
                .toJavaList();

        QueryResourceInfo resourceInfo =
                new QueryResourceInfo(
                        resource.getQueryMetadata().getType(),
                        urlSupplier.resourceUrl(queryId),
                        queryId,
                        urlSupplier.cursorStoreUrl(queryId),
                        cursorDriver.getInfo(resource.getQueryMetadata().getId(), resource.getCurrentCursorId()).isPresent() ?
                                Collections.singletonList(
                                        cursorDriver.getInfo(resource.getQueryMetadata().getId(), resource.getCurrentCursorId()).get())
                                : EMPTY_LIST)
                        .withInnerQueryResources(collect);
        return Optional.of(resourceInfo);
    }

    @Override
    public Optional<AsgQuery> getAsg(String queryId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        return Optional.of(queryResource.get().getAsgQuery());
    }

    @Override
    public Optional<Query> getV1(String queryId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        return Optional.of(queryResource.get().getQuery());
    }

    @Override
    public Optional<PlanWithCost<Plan, PlanDetailedCost>> explain(String queryId) {
        Optional<QueryResource> queryResource = resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        return Optional.of(queryResource.get().getExecutionPlan());
    }

    @Override
    public Optional<PlanNode<Plan>> planVerbose(String queryId) {
        Optional<QueryResource> queryResource = resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        return queryResource.get().getPlanNode();
    }

    @Override
    public Optional<Boolean> delete(String queryId) {
        Optional<QueryResource> resource = resourceStore.getQueryResource(queryId);
        if (!resource.isPresent())
            // F12 P4: an unknown query is 404, as on the cursor and page deletes (was 202 with false)
            return Optional.empty();
        //composite query delete
        resource.get().getInnerQueryResources().forEach(inner -> delete(inner.getQueryMetadata().getId()));
        return Optional.of(resourceStore.deleteQueryResource(queryId));
    }

    /**
     * Q40: checks the query the way {@code /run} and {@code /validate} ({@link #validateAndRewriteQuery}) do:
     * transform, rewrite, then validate. Validating before the rewrite refused a query that is valid only once
     * rewritten (a {@code RelUntyped} whose type the rewrite infers) while {@code /run} accepted it.
     */
    @Override
    public Optional<PlanWithCost<Plan, PlanDetailedCost>> plan(Query query) {
        AsgQuery rewrite = rewrite(transform(query));
        ValidationResult validation = validateAsgQuery(rewrite);
        if (!validation.valid())
            return Optional.of(new PlanWithCost.ErrorPlanWithCost(
                    new FuseError("PlanValidationError", validation.toString())));

        try {
            return Optional.of(planWithCost(QueryMetadata.random("plan", true), rewrite));
        } catch (Exception e) {
            return Optional.of(new PlanWithCost.ErrorPlanWithCost(new FuseError("NoValidPlanFound", e)));
        }
    }

    @Override
    public Optional<GraphTraversal> traversal(Query query) {
        final PlanWithCost<Plan, PlanDetailedCost> planWithCost = plan(query).get();
        return this.cursorDriver.traversal(planWithCost, query.getOnt());
    }

    private Collection<NamedParameter> extractInnerQueryParams(QueryResourceInfo queryResourceInfo) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryResourceInfo.getResourceId());
        List<EProp> parameterizedConstraints = AsgQueryUtil.getParameterizedConstraintEProps(queryResource.get().getAsgQuery());
        return parameterizedConstraints.stream()
                .map(eProp -> extractQueryProjectedParams(queryResource.get(), (ParameterizedConstraint) eProp.getCon()))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
    }

    private Optional<NamedParameter> extractQueryProjectedParams(QueryResource queryResource, ParameterizedConstraint con) {
        QueryNamedParameter namedParameter = (QueryNamedParameter) con.getParameter();
        String query = namedParameter.getQuery();
        Option<QueryResource> innerQuery = Stream.ofAll(queryResource.getInnerQueryResources())
                .find(p -> p.getQuery().getName().contains(query));

        if (!innerQuery.isEmpty()) {
            CursorResource cursorResource = innerQuery.get().getCursorResource(innerQuery.get().getCurrentCursorId()).get();
            PageResource pageResource = cursorResource.getPageResource(cursorResource.getCurrentPageId()).get();
            AssignmentsQueryResult result = (AssignmentsQueryResult) pageResource.getData();
            return Optional.of(AssignmentUtils.collectByTag(result, namedParameter.getName()));
        }

        return Optional.empty();
    }
    //endregion

    //region Protected Abstract Methods
    protected abstract QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata);

    protected abstract PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query);

    protected abstract AsgQuery rewrite(AsgQuery asgQuery);
    //endregion

    //region Fields
    private final CursorDriver cursorDriver;
    private final PageDriver pageDriver;
    private QueryTransformer<Query, AsgQuery> queryTransformer;
    private JsonQueryTransformerFactory transformerFactory;
    private QueryValidator<AsgQuery> queryValidator;
    private ResourceStore resourceStore;
    private final AppUrlSupplier urlSupplier;
    //endregion
}
