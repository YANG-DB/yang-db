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
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;

import java.util.Map;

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
        QueryResultBase results = nextResults(cursorResource, pageSize);
        //populate the page resource
        return pageResource
                .withResults(results)
                .withActualSize(results.getSize())
                .available();
    }

    /**
     * F26: a cursor whose budget (the engine's caps, lowered by its request) has a limit runs each page under it: one
     * {@link BudgetScope} per cursor, so counts add up over its pages. A page cut short is flagged {@code truncated}.
     */
    QueryResultBase nextResults(CursorResource cursorResource, int pageSize) {
        BudgetScope scope = cursorResource.getBudgetScope();
        if (scope == null) {
            CreateCursorRequest request = cursorResource.getCursorRequest();
            TraversalBudget budget = budgets.effective(request == null ? null : request.getBudget());
            // Q69: a cursor that asks for truncate gets a scope even without a limit: the engine's scan cap reads it
            if (!budget.isLimited() && budget.getOnBreach() != TraversalBudget.OnBreach.truncate) {
                return cursorResource.getCursor().getNextResults(pageSize);
            }
            scope = new BudgetScope(budget);
            cursorResource.setBudgetScope(scope);
        }
        QueryResultBase results = scope.run(() -> cursorResource.getCursor().getNextResults(pageSize));
        if (results != null && scope.getBreach() != null) {
            results.setTruncated(scope.getBreach());
        }
        return results;
    }

    private final TraversalBudgetSettings budgets;
    //endregion
}
