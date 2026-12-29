package com.yangdb.fuse.model.results;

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
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class TableQueryResultTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void testATableIsNamedColumnsAndRowsThatKeepNullsAndTypes() throws Exception {
        TableQueryResult table = new TableQueryResult(Arrays.asList("p.firstName", "n"),
                Arrays.asList(Arrays.<Object>asList("Elinor", 12L), Arrays.<Object>asList(null, 3L)));
        table.setQueryId("q1");

        String text = mapper.writeValueAsString(table);
        JsonNode json = mapper.readTree(text);
        assertEquals("table", json.get("resultType").asText());
        assertEquals("the type is written once", text.indexOf("resultType"), text.lastIndexOf("resultType"));
        assertEquals("[\"p.firstName\",\"n\"]", json.get("columns").toString());
        assertEquals("[[\"Elinor\",12],[null,3]]", json.get("rows").toString());
        assertFalse("a complete answer has no flag", json.has("truncated"));

        QueryResultBase read = mapper.readValue(text, QueryResultBase.class);
        assertEquals(TableQueryResult.class, read.getClass());
        assertEquals(2, read.getSize());
        assertNull(((TableQueryResult) read).getRows().get(1).get(0));
    }

    @Test
    public void testTheDataOfAPageSaysItIsATable() throws Exception {
        TableQueryResult table = new TableQueryResult(Collections.singletonList("n"), Collections.singletonList(Collections.singletonList(1L)));
        String text = mapper.writeValueAsString(new PageResourceInfo("url", "1", 10, 1, 0, true, table));
        assertEquals("table", mapper.readTree(text).get("data").get("resultType").asText());
        assertEquals("the type is written once", text.indexOf("resultType"), text.lastIndexOf("resultType"));
    }

    @Test
    public void testAPartialTableCarriesTheExplanationAndATableWithoutRowsKeepsItsColumns() throws Exception {
        TableQueryResult table = new TableQueryResult(Collections.singletonList("n"), Collections.emptyList());
        table.setTruncated(new BudgetBreach(BudgetBreach.MAX_GROUPS, 10, null).explained("groups are missing", Arrays.asList("a", "b")));

        String text = mapper.writeValueAsString(table);
        assertEquals("{\"budget\":\"maxGroups\",\"limit\":10,\"effect\":\"groups are missing\",\"alternatives\":[\"a\",\"b\"]}",
                mapper.readTree(text).get("truncated").toString());
        assertEquals("[]", mapper.readTree(text).get("rows").toString());
        BudgetBreach read = mapper.readValue(text, QueryResultBase.class).getTruncated();
        assertEquals("groups are missing", read.getEffect());
        assertEquals(Arrays.asList("a", "b"), read.getAlternatives());
    }
}
