package com.yangdb.fuse.executor.cursor;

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

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.discrete.CountTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.ForwardOnlyPathsTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.PathsTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.SubgraphTraversalCursor;
import com.yangdb.fuse.executor.cursor.promise.TraversalCursor;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.function.Function;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.mockito.Mockito.when;

/**
 * Q98: a page names the cursor it is a page of, also when the query has a later cursor. The projection cursor's is
 * {@code IndexProjectionCursorRunAgainTest}'s.
 */
public class PageCursorIdTest {
    /** the context of cursor {@code cursorId} of a query whose latest cursor is "2" */
    @SuppressWarnings("unchecked")
    private static TraversalCursorContext context(String cursorId) {
        QueryResource query = Mockito.mock(QueryResource.class);
        when(query.getCurrentCursorId()).thenReturn("2");
        when(query.getQueryMetadata()).thenReturn(new QueryMetadata(null, "q1", "q1", false, 0L, 0L));
        when(query.getAsgQuery()).thenReturn(AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Horse", "h")).build());
        when(query.getExecutionPlan()).thenReturn(new PlanWithCost<>(
                new Plan(new EntityOp(new AsgEBase<>(new ETyped(1, "h", "Horse", 0)))), null));
        Ontology ontology = Ontology.OntologyBuilder.anOntology()
                .withProperties(Collections.singleton(new Property("type", "type", "string"))).build();
        // no rows: the id is the page's, not a row's
        Traversal<?, Path> noRows = Mockito.mock(Traversal.class);
        return new TraversalCursorContext(null, null, null, ontology, query, new CreatePathsCursorRequest(), cursorId, null, noRows);
    }

    private static void assertPagesNameTheirOwnCursor(Function<TraversalCursorContext, BaseCursor> type) {
        Assert.assertEquals("the earlier cursor", "1", type.apply(context("1")).getNextResults(10).getCursorId());
        Assert.assertEquals("the latest cursor, as before", "2", type.apply(context("2")).getNextResults(10).getCursorId());
    }

    @Test
    public void testPathsPageNamesItsOwnCursor() {
        assertPagesNameTheirOwnCursor(PathsTraversalCursor::new);
    }

    @Test
    public void testForwardPathsPageNamesItsOwnCursor() {
        assertPagesNameTheirOwnCursor(ForwardOnlyPathsTraversalCursor::new);
    }

    @Test
    public void testCountPageNamesItsOwnCursor() {
        assertPagesNameTheirOwnCursor(CountTraversalCursor::new);
    }

    @Test
    public void testPromisePageNamesItsOwnCursor() {
        assertPagesNameTheirOwnCursor(TraversalCursor::new);
    }

    /** it copies the id of the paths page it reads, as the neighbourhood cursor does */
    @Test
    public void testSubgraphPageNamesItsOwnCursor() {
        assertPagesNameTheirOwnCursor(context -> new SubgraphTraversalCursor(new PathsTraversalCursor(context), Collections.emptyMap()));
    }
}
