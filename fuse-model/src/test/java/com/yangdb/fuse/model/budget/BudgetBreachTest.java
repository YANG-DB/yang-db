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
import org.junit.Test;

import static org.junit.Assert.*;

public class BudgetBreachTest {
    private static String message(String budget, String hop) {
        return new BudgetBreach(budget, 7, hop).message();
    }

    @Test
    public void testTheMessageOfATraversalBudgetNamesItsSettingAndTheHop() {
        assertEquals("traversal budget exceeded: maxNodes=7 at hop 'p'. Narrow the pattern, raise the budget up to the "
                + "engine's cap (fuse.traversal.budget.maxNodes), or ask for a truncated result with "
                + "createCursorRequest.budget.onBreach=truncate", message(TraversalBudget.MAX_NODES, "p"));
    }

    @Test
    public void testTheLimitsOfAnAggregateNameTheirSettingAndTheWayToAPartialAnswer() {
        assertTrue(message(BudgetBreach.MAX_GROUPS, null).startsWith("too many groups: more than fuse.aggregate.maxGroups=7."));
        assertTrue(message(BudgetBreach.MAX_MATCHES, null).contains("fuse.cursor.distinctMatches.max=7"));
        assertTrue(message(BudgetBreach.DERIVED_VALUES, "Airport").startsWith("'Airport' has more than 7 values"));
        for (String budget : new String[]{BudgetBreach.MAX_GROUPS, BudgetBreach.MAX_MATCHES, BudgetBreach.DERIVED_VALUES}) {
            assertTrue(message(budget, "x"), message(budget, "x").contains("onBreach=fail"));
        }
    }

    @Test
    public void testEachLimitKnowsTheSettingThatRaisesIt() {
        assertEquals("opensearch.default_search_size", new BudgetBreach(BudgetBreach.SCAN_LIMIT, 1, null).setting());
        assertEquals("opensearch.max_search_size", new BudgetBreach(BudgetBreach.LIMIT_CAP, 1, null).setting());
        assertEquals("fuse.aggregate.maxGroups", new BudgetBreach(BudgetBreach.MAX_GROUPS, 1, null).setting());
        assertTrue(new BudgetBreach(BudgetBreach.MAX_MATCHES, 1, null).setting().startsWith("fuse.cursor.distinctMatches.max"));
        assertTrue(new BudgetBreach(TraversalBudget.TIMEOUT_MS, 1, null).setting().startsWith("fuse.traversal.budget.timeoutMs"));
        assertNull("not a setting", new BudgetBreach(BudgetBreach.DERIVED_VALUES, 1, null).setting());
    }

    @Test
    public void testAFlagOfRowsIsWrittenAsBefore() throws Exception {
        assertEquals("{\"budget\":\"maxNodes\",\"limit\":3,\"hop\":\"A\"}",
                new ObjectMapper().writeValueAsString(new BudgetBreach("maxNodes", 3, "A")));
    }
}
