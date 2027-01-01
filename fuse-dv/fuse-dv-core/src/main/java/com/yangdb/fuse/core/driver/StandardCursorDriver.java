package com.yangdb.fuse.core.driver;

/*-
 * #%L
 * fuse-dv-core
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
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.dispatcher.driver.CursorDriverBase;
import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.gta.PlanTraversalTranslator;
import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.dispatcher.profile.QueryProfileInfo;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.executor.CompositeTraversalCursorContext;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.executor.ontology.UniGraphProvider;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateInnerQueryCursorRequest;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.opensearch.transport.client.Client;
import org.unipop.process.Profiler;
import org.unipop.process.Profiler.Noop;

import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.utils.PlanUtil;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.opensearch.ExceptionsHelper;
import org.opensearch.OpenSearchException;
import org.opensearch.action.search.CreatePitAction;
import org.opensearch.action.search.CreatePitRequest;
import org.opensearch.action.search.CreatePitResponse;
import org.opensearch.action.search.DeletePitAction;
import org.opensearch.action.search.DeletePitRequest;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.rest.RestStatus;
import org.opensearch.search.builder.PointInTimeBuilder;
import org.opensearch.search.builder.SearchSourceBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgCompositeQuery.hasInnerQuery;
import static org.unipop.process.Profiler.PROFILER;

/**
 * Created by lior.perry on 20/02/2017.
 */
public class StandardCursorDriver extends CursorDriverBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(StandardCursorDriver.class);
    private final Client client;
    private final GraphElementSchemaProviderFactory schemaProvider;

    //region Constructors
    @Inject
    public StandardCursorDriver(
            Client client,
            ResourceStore resourceStore,
            PageDriver pageDriver,
            OntologyProvider ontologyProvider,
            GraphElementSchemaProviderFactory schemaProviderFactory,
            PlanTraversalTranslator planTraversalTranslator,
            CursorFactory cursorFactory,
            UniGraphProvider uniGraphProvider,
            AppUrlSupplier urlSupplier,
            MetricRegistry registry) {
        super(registry, resourceStore, urlSupplier);
        this.client = client;
        this.schemaProvider = schemaProviderFactory;
        this.pageDriver = pageDriver;
        this.ontologyProvider = ontologyProvider;
        this.planTraversalTranslator = planTraversalTranslator;
        this.cursorFactory = cursorFactory;
        this.uniGraphProvider = uniGraphProvider;
    }
    //endregion

    //region CursorDriverBase Implementation
    @Override
    protected CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest) {
        PlanWithCost<Plan, PlanDetailedCost> executionPlan = queryResource.getExecutionPlan();
        Ontology ontology = ontology(queryResource);

        GraphTraversal<?, ?> traversal = createTraversal(executionPlan, ontology, queryResource.getAsgQuery().getScoreOrder());

        //execution context
        String prefix = String.format("%s.%s", queryResource.getQueryMetadata().getId(), cursorId);
        traversal.asAdmin().getSideEffects().register(CONTEXT, () -> prefix, null);

        //a consistent cursor reads one Point in Time for all its searches and pages (ROADMAP 7.8)
        if (isConsistent(cursorRequest)) {
            openPointInTime(queryResource, cursorId, ontology);
        }
        return cursorResource(queryResource, cursorId, cursorRequest, ontology, traversal);
    }

    @Override
    public CursorResource resume(QueryResource query, CursorResource saved) {
        final Ontology ontology = ontology(query);
        final boolean done = CursorResource.DONE.equals(saved.getState());
        final GraphTraversal<?, ?> traversal = done ? noRows(ontology) :
                createTraversal(query.getExecutionPlan(), ontology, query.getAsgQuery().getScoreOrder());
        final String queryId = query.getQueryMetadata().getId();
        final String prefix = PointInTimes.cursorContext(queryId, saved.getCursorId());
        traversal.asAdmin().getSideEffects().register(CONTEXT, () -> prefix, null);
        if (!done) {
            final String pitId = saved.getPosition().getPointInTime();
            requireOpen(queryId, saved.getCursorId(), pitId);
            requireOwnRowNumbers(queryId, saved);
            final Map<String, String> aliasQueries = AliasQueries.of(this.client, pointInTimeIndices(query.getExecutionPlan().getPlan(), this.schemaProvider.get(ontology)));
            //a handle this task still has on it, from holding the cursor before, must not delete it when it is replaced
            PointInTimes.forget(prefix);
            registerPointInTime(query, saved.getCursorId(), pitId, aliasQueries);
        }
        return cursorResource(query, saved.getCursorId(), saved.getCursorRequest(), ontology, traversal);
    }

    private GraphTraversal<?, ?> noRows(Ontology ontology) {
        try {
            return uniGraphProvider.getGraph(ontology).traversal().inject();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    /** the Point in Time is still there: its keep-alive ends when no page is asked for longer than the query's ttl */
    private void requireOpen(String queryId, String cursorId, String pitId) {
        try {
            this.client.prepareSearch().setSize(0).setAllowPartialSearchResults(false)
                    .setPointInTime(new PointInTimeBuilder(pitId)).get();
        } catch (OpenSearchException e) {
            if (e.status() != RestStatus.NOT_FOUND) throw e;
            throw CursorInterruptedException.notResumable(queryId, cursorId, "its Point in Time has expired");
        }
    }

    /** a projection writes its rows again under the numbers they had: no other cursor of the query may have those now */
    private void requireOwnRowNumbers(String queryId, CursorResource saved) {
        final Long firstRow = saved.getPosition().getFirstRow();
        if (firstRow != null && ProjectionReader.othersSavedFrom(this.client, queryId, saved.getCursorId(), firstRow)) {
            throw CursorInterruptedException.notResumable(queryId, saved.getCursorId(),
                    "another projection of its query has saved rows since, under the same row numbers");
        }
    }

    private Ontology ontology(QueryResource queryResource) {
        //get the ontology name from the asg query since a transformation between ontologies might have occurred - see AsgMappingStrategy
        return this.ontologyProvider.get(queryResource.getAsgQuery().getOnt())
                .orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("No target Ontology field found ", "No target Ontology field found for " + queryResource.getAsgQuery().getOnt())));
    }

    private CursorResource cursorResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest,
                                          Ontology ontology, GraphTraversal<?, ?> traversal) {
        //default no operation profiler - no memory footprint or activity
        traversal.asAdmin().getSideEffects().register(PROFILER, () -> Noop.instance, null);

//      activate profiling configuration - override noop default profiler with a real one - large memory footprint - caution
        if (cursorRequest.isProfile()) {
            traversal.asAdmin().getSideEffects().register(PROFILER, Profiler.Impl::new, null);
        }

        //todo in case of composite cursor -> add depended cursors for query
        //if query has inner queries -> create new CreateInnerQueryCursorRequest(cursorRequest)
        TraversalCursorContext context = createContext(queryResource, cursorRequest, cursorId, ontology, traversal);
        Cursor cursor = this.cursorFactory.createCursor(context);
        Profiler profiler = traversal.asAdmin().getSideEffects().get(PROFILER);

        return new CursorResource(cursorId, cursor, new QueryProfileInfo.QueryProfileInfoImpl(profiler.get()), cursorRequest);
    }

    /** the request's choice, else opensearch.paging.mode (scroll unless set to pit) */
    @Override
    protected boolean isConsistent(CreateCursorRequest cursorRequest) {
        return cursorRequest.getConsistent() != null
                ? cursorRequest.getConsistent()
                : PAGING_MODE_PIT.equalsIgnoreCase(this.pagingMode);
    }

    private void openPointInTime(QueryResource query, String cursorId, Ontology ontology) {
        Set<String> indices = pointInTimeIndices(query.getExecutionPlan().getPlan(), this.schemaProvider.get(ontology));
        if (indices.isEmpty()) {
            return; // nothing to search: the cursor's searches have no indices either
        }
        // before the PIT is open: a refused request would leave it behind
        Map<String, String> aliasQueries = AliasQueries.of(this.client, indices);
        CreatePitRequest request = new CreatePitRequest(TimeValue.timeValueMillis(keepAlive(query)), false, indices.toArray(new String[0]));
        // the schema may name indices that don't exist (a nested type, e.g. Dragons' profession, or a type with no data
        // yet), and the plan's searches may not need them: the PIT skips them. Q87: a scroll search on one is refused
        request.indicesOptions(org.opensearch.action.support.IndicesOptions.LENIENT_EXPAND_OPEN);
        CreatePitResponse response = this.client.execute(CreatePitAction.INSTANCE, request).actionGet();
        registerPointInTime(query, cursorId, response.getId(), aliasQueries);
    }

    /** the PIT lives while the cursor may still be read: the query's ttl between pages (each search extends it) */
    private static long keepAlive(QueryResource query) {
        final long ttl = query.getQueryMetadata().getTtl();
        return ttl > 0 ? ttl : DEFAULT_PIT_KEEP_ALIVE_MS;
    }

    void registerPointInTime(QueryResource query, String cursorId, String pitId, Map<String, String> aliasQueries) {
        final String queryId = query.getQueryMetadata().getId();
        final long keepAlive = keepAlive(query);
        PointInTimes.register(PointInTimes.cursorContext(queryId, cursorId), new PointInTimes.Handle(pitId, keepAlive, aliasQueries,
                answered -> extendPointInTime(pitId, keepAlive, answered), () -> {
            //F35.3b: not when another engine task went on with the cursor: it reads this PIT now
            if (this.resourceStore.holdsCursor(queryId, cursorId)) {
                this.client.execute(DeletePitAction.INSTANCE, new DeletePitRequest(pitId),
                        ActionListener.wrap(r -> { }, e -> { /* expires with its keep-alive anyway */ }));
            }
        }));
    }

    /**
     * Q170: a search for no rows, which the page being read does not wait for. Not by {@code prepareSearch}: this client
     * is a request's, and refuses that once it is older than the request's timeout, as the one of a long projection is.
     */
    private void extendPointInTime(String pitId, long keepAliveMillis, Runnable answered) {
        final SearchRequest request = new SearchRequest().allowPartialSearchResults(false).source(new SearchSourceBuilder().size(0)
                .pointInTimeBuilder(new PointInTimeBuilder(pitId).setKeepAlive(TimeValue.timeValueMillis(keepAliveMillis))));
        this.client.execute(SearchAction.INSTANCE, request, ActionListener.runAfter(ActionListener.wrap(r -> { }, e -> {
            //not found: deleted just now with its cursor's last page, or expired, which the cursor's next search reports
            if (ExceptionsHelper.status(e) != RestStatus.NOT_FOUND) {
                LOGGER.warn("a cursor's Point in Time was not extended: {}", e.toString());
            }
        }), answered));
    }

    /**
     * The indices the PIT is opened on, no more than the plan reads: each of their shards holds one PIT context on the
     * cluster. To {@link #planIndices}, a search that starts at a derived entity adds those of every relationship the
     * entity is derived from, also of one the query doesn't name (Q132).
     */
    static Set<String> pointInTimeIndices(Plan plan, GraphElementSchemaProvider schema) {
        Set<String> indices = planIndices(plan, schema);
        PlanOp previous = null;
        for (PlanOp op : PlanUtil.<Plan>flat(plan).getOps()) {
            // after a relationship, the entity is its end: it is read from the relationship, not searched
            if (op.getClass().equals(EntityOp.class) && !(previous instanceof RelationOp || previous instanceof RelationFilterOp)) {
                Set<String> types = typesOf((EntityOp) op, schema);
                if (DerivedVertexSearch.onlyDerived(schema, types)) {
                    types.forEach(type -> DerivedVertexSearch.sources(schema, type).forEach(source ->
                            source.getIndexPartitions().get().getIndices().forEach(indices::add)));
                }
            }
            previous = op;
        }
        return indices;
    }

    private static Set<String> typesOf(EntityOp op, GraphElementSchemaProvider schema) {
        Set<String> types = new LinkedHashSet<>();
        EEntityBase e = op.getAsgEbase().geteBase();
        if (e instanceof ETyped) {
            types.add(((ETyped) e).geteType());
        } else if (e instanceof EUntyped && !((EUntyped) e).getvTypes().isEmpty()) {
            types.addAll(((EUntyped) e).getvTypes());
        } else {
            schema.getVertexLabels().forEach(types::add);
        }
        return types;
    }

    /**
     * The indices of a plan's entity and relationship types in the physical schema (all vertex types for an untyped
     * entity).
     */
    public static Set<String> planIndices(Plan plan, GraphElementSchemaProvider schema) {
        Set<String> labelsV = new LinkedHashSet<>();
        Set<String> labelsE = new LinkedHashSet<>();
        Plan flat = PlanUtil.flat(plan);
        for (PlanOp op : flat.getOps()) {
            if (op instanceof EntityOp) {
                labelsV.addAll(typesOf((EntityOp) op, schema));
            } else if (op instanceof RelationOp) {
                labelsE.add(((RelationOp) op).getAsgEbase().geteBase().getrType());
            }
        }
        Set<String> indices = new LinkedHashSet<>();
        labelsV.forEach(l -> schema.getVertexSchemas(l).forEach(v -> v.getIndexPartitions()
                .ifPresent(p -> p.getIndices().forEach(indices::add))));
        labelsE.forEach(l -> schema.getEdgeSchemas(l).forEach(e -> e.getIndexPartitions()
                .ifPresent(p -> p.getIndices().forEach(indices::add))));
        return indices;
    }

    @com.google.inject.Inject(optional = true)
    public void setPagingMode(@Named(PAGING_MODE) String pagingMode) {
        this.pagingMode = pagingMode;
    }

    protected TraversalCursorContext createContext(QueryResource queryResource, CreateCursorRequest cursorRequest, String cursorId, Ontology ontology, GraphTraversal<?, ?> traversal) {
        String prefix = String.format("%s.%s", queryResource.getQueryMetadata().getId(), cursorId);
        TraversalCursorContext context = new TraversalCursorContext(
                client,
                schemaProvider.get(ontology),
                ontologyProvider,
                ontology,
                queryResource,
                cursorRequest,
                cursorId,
                new CursorRuntimeProvision.MetricRegistryCursorRuntimeProvision(prefix, registry),
                traversal.path());
        if (hasInnerQuery(queryResource.getAsgQuery())) {
            List<QueryResource> queryResources = Stream.ofAll(queryResource.getInnerQueryResources()).toJavaList();
            //first level (hierarchy) inner queries
            return new CompositeTraversalCursorContext(
                    new TraversalCursorContext(
                            client,
                            schemaProvider.get(ontology),
                            ontologyProvider,
                            ontology,
                            queryResource,
                            new CreateInnerQueryCursorRequest(cursorRequest),
                            cursorId,
                            new CursorRuntimeProvision.MetricRegistryCursorRuntimeProvision(prefix, registry),
                            traversal.path()), queryResources);
        }
        return context;
    }

    protected GraphTraversal<?, ?> createTraversal(PlanWithCost<Plan, PlanDetailedCost> plan, Ontology ontology) {
        return createTraversal(plan, ontology, null);
    }

    protected GraphTraversal<?, ?> createTraversal(PlanWithCost<Plan, PlanDetailedCost> plan, Ontology ontology, Long scoreOrder) {
        try {
            return this.planTraversalTranslator.translate(
                    plan,
                    new TranslationContext(
                            new Ontology.Accessor(ontology),
                            uniGraphProvider.getGraph(ontology).traversal(),
                            scoreOrder));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    @Override
    public Optional<GraphTraversal> traversal(PlanWithCost plan, String ontology) {
        return Optional.of(createTraversal(plan, this.ontologyProvider.get(ontology)
                .orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("No target Ontology field found ", "No target Ontology found for " + ontology)))));
    }

    //endregion

    //region Fields
    public static final String PAGING_MODE = "opensearch.paging.mode";
    public static final String PAGING_MODE_PIT = "pit";
    static final long DEFAULT_PIT_KEEP_ALIVE_MS = 5 * 60 * 1000;
    private String pagingMode = "scroll";
    private OntologyProvider ontologyProvider;
    private PlanTraversalTranslator planTraversalTranslator;
    private CursorFactory cursorFactory;
    private UniGraphProvider uniGraphProvider;


    //endregion
}
