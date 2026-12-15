package com.yangdb.fuse.model.transport.cursor;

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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.results.NeighbourhoodQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

/**
 * F29: the neighbourhood cursor's request and result as JSON.
 */
public class CreateNeighbourhoodCursorRequestTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    public void testRequestReadsTagTextKnnAggregateMaxIdsAndBudget() throws Exception {
        String json = "{\"cursorType\":\"neighbourhood\",\"tag\":\"d\","
                + "\"text\":{\"field\":\"name\",\"query\":\"Vermithrax\"},"
                + "\"knn\":{\"field\":\"embedding\",\"vector\":[0.5,1],\"k\":3},"
                + "\"aggregate\":{\"field\":\"color\",\"size\":5},\"maxIds\":100,"
                + "\"budget\":{\"maxNodes\":10,\"onBreach\":\"truncate\"},"
                + "\"createPageRequest\":{\"pageSize\":20}}";
        CreateNeighbourhoodCursorRequest request = MAPPER.readValue(json, CreateNeighbourhoodCursorRequest.class);
        assertEquals(CreateNeighbourhoodCursorRequest.CursorType, request.getCursorType());
        assertEquals("d", request.getTag());
        assertEquals("name", request.getText().getField());
        assertEquals("Vermithrax", request.getText().getQuery());
        assertEquals("embedding", request.getKnn().getField());
        assertEquals(Arrays.asList(0.5f, 1f), request.getKnn().getVector());
        assertEquals(Integer.valueOf(3), request.getKnn().getK());
        assertEquals("color", request.getAggregate().getField());
        assertEquals(Integer.valueOf(5), request.getAggregate().getSize());
        assertEquals(Long.valueOf(100), request.getMaxIds());
        assertEquals(TraversalBudget.OnBreach.truncate, request.getBudget().getOnBreach());
        assertEquals(20, request.getCreatePageRequest().getPageSize());
    }

    @Test
    public void testRequestWithOnlyATagLeavesTheSearchesOut() throws Exception {
        CreateNeighbourhoodCursorRequest request = MAPPER.readValue(
                "{\"cursorType\":\"neighbourhood\",\"tag\":\"d\"}", CreateNeighbourhoodCursorRequest.class);
        assertNull(request.getText());
        assertNull(request.getKnn());
        assertNull(request.getAggregate());
        assertNull(request.getMaxIds());
        JsonNode written = MAPPER.valueToTree(request);
        assertFalse(written.has("text"));
        assertFalse(written.has("maxIds"));
        assertEquals("d", written.get("tag").asText());
    }

    @Test
    public void testResultIsWrittenWithItsResultTypeAndReadBackAsAQueryResult() throws Exception {
        NeighbourhoodQueryResult result = new NeighbourhoodQueryResult();
        result.setTag("d");
        result.setType("Dragon");
        result.setReached(7);
        result.setTotal(1);
        result.getHits().add(new NeighbourhoodQueryResult.Hit("1", 2.5f, null));
        NeighbourhoodQueryResult.Aggregation aggregation = new NeighbourhoodQueryResult.Aggregation("color");
        aggregation.getValues().add(new NeighbourhoodQueryResult.Value("BLUE", 1));
        result.setAggregation(aggregation);
        result.setTruncated(new BudgetBreach(BudgetBreach.MAX_IDS, 7, "d"));

        JsonNode written = MAPPER.valueToTree(result);
        assertEquals("neighbourhood", written.get("resultType").asText());
        assertEquals(7, written.get("reached").asLong());
        assertEquals("1", written.get("hits").get(0).get("id").asText());
        assertEquals("BLUE", written.get("aggregation").get("values").get(0).get("value").asText());
        assertEquals("maxIds", written.get("truncated").get("budget").asText());
        assertFalse("no stats for a text field", written.get("aggregation").has("stats"));

        QueryResultBase read = MAPPER.readValue(MAPPER.writeValueAsString(result), QueryResultBase.class);
        assertTrue(read instanceof NeighbourhoodQueryResult);
        assertEquals(1, read.getSize());
    }

    @Test
    public void testMaxIdsBreachNamesTheCapTheTagAndWhatToDo() {
        String message = new BudgetBreach(BudgetBreach.MAX_IDS, 100, "d").message();
        assertTrue(message, message.contains("maxIds=100"));
        assertTrue(message, message.contains("'d'"));
        assertTrue(message, message.contains("fuse.neighbourhood.maxIds"));
        assertTrue(message, message.contains("onBreach=truncate"));
        // the traversal budgets keep their message
        assertTrue(new BudgetBreach("maxNodes", 3, "A").message().startsWith("traversal budget exceeded: maxNodes=3 at hop 'A'"));
    }
}
