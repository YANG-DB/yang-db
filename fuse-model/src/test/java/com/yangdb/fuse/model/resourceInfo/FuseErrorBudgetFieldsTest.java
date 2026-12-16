package com.yangdb.fuse.model.resourceInfo;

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
import com.fasterxml.jackson.databind.JsonNode;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import org.junit.Assert;
import org.junit.Test;

import static com.yangdb.fuse.model.JsonTreeAssert.assertJsonMatches;

/**
 * F12: a budget refusal's error carries the budget, its limit and the hop as fields next to its text; other errors
 * render as before (errorCode, errorDescription only).
 */
public class FuseErrorBudgetFieldsTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    public void testBudgetRefusalCarriesBudgetLimitAndHopNextToItsText() throws Exception {
        BudgetBreach breach = new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A");
        FuseError error = new FuseError.Unprocessable("traversal budget", breach.message(), breach);
        assertJsonMatches("{errorCode: 'traversal budget', errorDescription: '" + breach.message().replace("'", "\\'")
                + "', budget: 'maxNodes', limit: 3, hop: 'A'}", MAPPER.writeValueAsString(error));
    }

    @Test
    public void testNeighbourhoodTooLargeCarriesLimitAndHopOnly() throws Exception {
        BudgetBreach breach = new BudgetBreach(BudgetBreach.MAX_IDS, 50, "d");
        FuseError error = new FuseError.Unprocessable("traversal budget", breach.message(), breach);
        Assert.assertTrue(error.getErrorDescription().startsWith("neighbourhood too large: more than maxIds=50"));
        assertJsonMatches("{errorCode: 'traversal budget', errorDescription: '" + breach.message().replace("'", "\\'")
                + "', limit: 50, hop: 'd'}", MAPPER.writeValueAsString(error));
    }

    @Test
    public void testOtherErrorsRenderWithoutBudgetFields() throws Exception {
        assertJsonMatches("{errorCode: 'Query', errorDescription: 'not found'}",
                MAPPER.writeValueAsString(new FuseError.NotFound("Query", "not found")));
        assertJsonMatches("{errorCode: 'traversal budget', errorDescription: 'text'}",
                MAPPER.writeValueAsString(new FuseError.Unprocessable("traversal budget", "text")));
    }

    @Test
    public void testBudgetFieldsReadBack() throws Exception {
        FuseError read = MAPPER.readValue("{\"errorCode\":\"c\",\"errorDescription\":\"d\",\"budget\":\"maxFrontier\","
                + "\"limit\":7,\"hop\":\"r\"}", FuseError.class);
        Assert.assertEquals("maxFrontier", read.getBudget());
        Assert.assertEquals(Long.valueOf(7), read.getLimit());
        Assert.assertEquals("r", read.getHop());
    }

    /** the page route answers the exception itself as its error: the fields sit next to its message */
    @Test
    public void testBudgetExceptionRendersFieldsNextToItsMessage() throws Exception {
        JsonNode node = MAPPER.readTree(MAPPER.writeValueAsString(
                new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_FRONTIER, 5, "r"))));
        Assert.assertTrue(node.path("message").asText().startsWith("traversal budget exceeded: maxFrontier=5 at hop 'r'"));
        Assert.assertEquals("maxFrontier", node.path("budget").asText());
        Assert.assertEquals(5, node.path("limit").asLong());
        Assert.assertEquals("r", node.path("hop").asText());
    }

    @Test
    public void testNeighbourhoodExceptionRendersLimitAndHopOnly() throws Exception {
        JsonNode node = MAPPER.readTree(MAPPER.writeValueAsString(
                new BudgetExceededException(new BudgetBreach(BudgetBreach.MAX_IDS, 50, "d"))));
        Assert.assertTrue(node.path("message").asText().startsWith("neighbourhood too large: more than maxIds=50"));
        Assert.assertFalse(node.toString(), node.has("budget"));
        Assert.assertEquals(50, node.path("limit").asLong());
        Assert.assertEquals("d", node.path("hop").asText());
    }
}
