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
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;

import java.util.List;

/**
 * Created by lior.perry on 08/03/2017.
 */
public class StandardPageDriver extends PageDriverBase {
    //region Constructors
    @Inject
    public StandardPageDriver(ResourceStore resourceStore, AppUrlSupplier urlSupplier, GraphWriterStrategy strategy,
                              TraversalBudgetSettings budgets) {
        super(resourceStore, urlSupplier, strategy);
        this.budgets = budgets;
    }
    //endregion

    //region PageDriverBase Implementation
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
            TraversalBudget budget = budgets.effective(request == null ? null : request.getBudget());
            // Q68: a graph cursor's page is the whole graph read so far, so its nodes add up over the pages
            scope = new BudgetScope(budget,
                    isPlainScan(queryResource.getAsgQuery()) && !(request instanceof CreateGraphCursorRequest));
            cursorResource.setBudgetScope(scope);
        }
        QueryResultBase results = scope.run(() -> cursorResource.getCursor().getNextResults(pageSize));
        if (results != null && scope.getBreach() != null) {
            results.setTruncated(scope.getBreach());
        } else if (results != null && results.getTruncated() == null && results.getSize() < pageSize) {
            // Q73: on the last page only (shorter than asked for): a client may stop at a page flagged truncated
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
    //endregion
}
