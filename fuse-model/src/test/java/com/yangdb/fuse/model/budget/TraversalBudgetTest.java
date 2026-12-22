package com.yangdb.fuse.model.budget;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateForwardOnlyPathTraversalCursorRequest;
import org.junit.Test;

import static com.yangdb.fuse.model.JsonTreeAssert.assertJsonMatches;
import static com.yangdb.fuse.model.budget.TraversalBudget.OnBreach.fail;
import static com.yangdb.fuse.model.budget.TraversalBudget.OnBreach.truncate;
import static org.junit.Assert.*;

public class TraversalBudgetTest {
    @Test
    public void testRequestLowersTheConfiguredCaps() {
        TraversalBudget caps = new TraversalBudget(1000L, 100L, 50L, 60000L, null);
        TraversalBudget asked = new TraversalBudget(10L, null, 5L, null, truncate);
        assertEquals(new TraversalBudget(10L, 100L, 5L, 60000L, truncate), TraversalBudget.effective(caps, asked));
    }

    @Test
    public void testRequestCannotRaiseAConfiguredCap() {
        TraversalBudget caps = new TraversalBudget(1000L, 100L, 50L, 60000L, fail);
        TraversalBudget asked = new TraversalBudget(5000L, 500L, 500L, 600000L, null);
        assertEquals(new TraversalBudget(1000L, 100L, 50L, 60000L, fail), TraversalBudget.effective(caps, asked));
    }

    @Test
    public void testRequestLowersTheMaxPathsCapNeverRaisesIt() {
        TraversalBudget caps = new TraversalBudget().withMaxPaths(100L);
        assertEquals(Long.valueOf(10), TraversalBudget.effective(caps, new TraversalBudget().withMaxPaths(10L)).getMaxPaths());
        assertEquals(Long.valueOf(100), TraversalBudget.effective(caps, new TraversalBudget().withMaxPaths(500L)).getMaxPaths());
        assertTrue(TraversalBudget.effective(null, new TraversalBudget().withMaxPaths(1L)).isLimited());
    }

    @Test
    public void testNoCapsNoRequestIsUnlimitedAndFails() {
        TraversalBudget effective = TraversalBudget.effective(null, null);
        assertFalse(effective.isLimited());
        assertEquals(fail, effective.getOnBreach());
    }

    @Test
    public void testRequestAloneSetsLimitsWhenNoCapIsConfigured() {
        TraversalBudget effective = TraversalBudget.effective(new TraversalBudget(), new TraversalBudget(null, null, 3L, null, null));
        assertTrue(effective.isLimited());
        assertEquals(Long.valueOf(3), effective.getMaxEdgesPerNode());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNegativeRequestedLimitIsRefused() {
        TraversalBudget.effective(null, new TraversalBudget(-1L, null, null, null, null));
    }

    @Test
    public void testCursorRequestReadsBudgetFromJson() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CreateCursorRequest request = mapper.readValue("{\"cursorType\":\"paths\",\"budget\":{\"maxEdgesPerNode\":2,"
                + "\"timeoutMs\":500,\"onBreach\":\"truncate\"}}", CreateForwardOnlyPathTraversalCursorRequest.class);
        assertEquals(new TraversalBudget(null, null, 2L, 500L, truncate), request.getBudget());
    }

    @Test
    public void testCursorRequestReadsMaxPathsFromJson() throws Exception {
        CreateCursorRequest request = new ObjectMapper().readValue("{\"cursorType\":\"paths\",\"budget\":{\"maxPaths\":7}}",
                CreateForwardOnlyPathTraversalCursorRequest.class);
        assertEquals(new TraversalBudget().withMaxPaths(7L), request.getBudget());
    }

    @Test
    public void testCursorRequestWithoutBudgetWritesNoBudgetField() throws Exception {
        String json = new ObjectMapper().writeValueAsString(new CreateForwardOnlyPathTraversalCursorRequest());
        assertFalse(json, json.contains("budget"));
    }

    @Test
    public void testTruncatedResultCarriesTheBreach() throws Exception {
        QueryResultBase result = new AssignmentsQueryResult<>();
        result.setTruncated(new BudgetBreach(TraversalBudget.MAX_EDGES_PER_NODE, 2, "B"));
        String json = new ObjectMapper().writeValueAsString(result);
        assertJsonMatches("{\"budget\":\"maxEdgesPerNode\",\"limit\":2,\"hop\":\"B\"}",
                new ObjectMapper().readTree(json).get("truncated").toString());
    }

    @Test
    public void testUntruncatedResultWritesNoTruncatedField() throws Exception {
        String json = new ObjectMapper().writeValueAsString(new AssignmentsQueryResult<>());
        assertFalse(json, json.contains("truncated"));
    }
}
