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

import com.google.inject.Inject;
import com.yangdb.fuse.client.export.GraphWriter;
import com.yangdb.fuse.client.export.GraphWriterStrategy;
import com.yangdb.fuse.dispatcher.driver.PageDriverBase;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.executor.materialized.MaterializedEntities;
import com.yangdb.fuse.executor.ontology.schema.OntologySchemas;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.TableQueryResult;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import org.opensearch.ExceptionsHelper;
import org.opensearch.index.IndexNotFoundException;

import java.util.List;
import java.util.Optional;

/**
 * Created by lior.perry on 08/03/2017.
 */
public class StandardPageDriver extends PageDriverBase {
    //region Constructors
    @Inject
    public StandardPageDriver(ResourceStore resourceStore, AppUrlSupplier urlSupplier, GraphWriterStrategy strategy,
                              TraversalBudgetSettings budgets, OntologySchemas ontologies) {
        super(resourceStore, urlSupplier, strategy);
        this.budgets = budgets;
        this.ontologies = ontologies;
    }

    /** F51.3: when set, the profile of a call says how old the materialized entities of its ontology are */
    @Inject(optional = true)
    public void setMaterializedEntities(MaterializedEntities materialized) {
        this.materialized = materialized;
    }
    //endregion

    //region PageDriverBase Implementation
    @Override
    public Optional<Object> getData(String queryId, String cursorId, String pageId) {
        ProfileScope profile = ProfileScope.current();
        if (profile != null && materialized != null) {
            ProfileScope.Phase outside = profile.enter(null); // not the query's own time
            this.resourceStore.getQueryResource(queryId).ifPresent(query ->
                    profile.setMaterialized(materialized.read(query.getAsgQuery().getOnt())));
            profile.exit(outside);
        }
        return super.getData(queryId, cursorId, pageId);
    }

    @Override
    protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
        PageResource<QueryResultBase> pageResource = new PageResource<>(pageId, pageSize);
        //drain results from storage, within the cursor's traversal budget (F26)
        QueryResultBase results = nextResults(queryResource, cursorResource, pageSize);
        //populate the page resource
        return pageResource
                .withResults(results)
                .withActualSize(results.getSize())
                .available();
    }

    /**
     * F26: a cursor runs each page under its budget (the engine's caps, lowered by its request): one {@link BudgetScope}
     * per cursor, so counts add up over its pages, except the nodes of a plain scan (Q68). A page cut short is flagged
     * {@code truncated}. A cursor without any limit has a scope too: the engine's caps on a search (Q69, Q73) flag it.
     */
    QueryResultBase nextResults(QueryResource queryResource, CursorResource cursorResource, int pageSize) {
        BudgetScope scope = cursorResource.getBudgetScope();
        if (scope == null) {
            CreateCursorRequest request = cursorResource.getCursorRequest();
            TraversalBudget asked = request == null ? null : request.getBudget();
            TraversalBudget budget = budgets.effective(asked);
            // Q68: a graph cursor's page is the whole graph read so far, so its nodes add up over the pages; a graph
            // hierarchy cursor's page is the graph of its own matches (Q106)
            boolean wholeGraph = request instanceof CreateGraphCursorRequest && !(request instanceof CreateGraphHierarchyCursorRequest);
            scope = new BudgetScope(budget, isPlainScan(queryResource.getAsgQuery()) && !wholeGraph);
            if (queryResource.getAsgQuery().getAggregation() != null) {
                // F18: an aggregate cut short is partial and says so, unless its request asks for fail
                if (asked == null || asked.getOnBreach() == null) {
                    budget.setOnBreach(TraversalBudget.OnBreach.truncate);
                }
                scope.forAggregate();
            }
            cursorResource.setBudgetScope(scope);
        }
        QueryResultBase results;
        try {
            results = scope.run(() -> cursorResource.getCursor().getNextResults(pageSize));
        } catch (RuntimeException e) {
            // Q87: a search on an index that does not exist is a mapping to fix: a refusal that names it
            IndexNotFoundException missing = (IndexNotFoundException) ExceptionsHelper.unwrap(e, IndexNotFoundException.class);
            if (missing == null) {
                throw e;
            }
            FuseError.Refusal refusal = ontologies.missingIndex(queryResource.getAsgQuery().getOnt(), missing.getIndex().getName());
            throw new FuseError.FuseErrorException(refusal.getErrorDescription(), e, refusal);
        }
        if (results instanceof TableQueryResult) {
            return results; // F18: every page says itself what a limit left out of the numbers
        }
        if (queryResource.getAsgQuery().getAggregation() != null) {
            // F18: a cursor bound by another module or an extension: its rows are not the answer
            String why = "this engine's " + cursorResource.getCursorRequest().getCursorType() + " cursor does not compute an aggregate";
            throw new FuseError.FuseErrorException(why, new FuseError.Refusal("Unsupported Cypher RETURN", why));
        }
        if (results != null && scope.getBreach() != null) {
            results.setTruncated(scope.getBreach());
        } else if (results != null && results.getTruncated() == null
                && cursorResource.getCursor().isExhausted(pageSize, results.getSize())) {
            // Q73: on the last page only: a client may stop at a page flagged truncated
            results.setTruncated(scope.getFlagged());
        }
        return results;
    }

    /** Q68: the query reads one type (with its subtypes, F47) and follows no relationship, so maxNodes has no fan-out to bound */
    static boolean isPlainScan(AsgQuery query) {
        List<AsgEBase<EBase>> steps = AsgQueryUtil.elements(query,
                element -> element.geteBase() instanceof EEntityBase || element.geteBase() instanceof Rel);
        if (steps.size() != 1) {
            return false;
        }
        EBase node = steps.get(0).geteBase();
        return node instanceof ETyped || node instanceof EUntyped && !((EUntyped) node).getvTypes().isEmpty();
    }

    private final TraversalBudgetSettings budgets;
    private final OntologySchemas ontologies;
    private MaterializedEntities materialized;
    //endregion
}
