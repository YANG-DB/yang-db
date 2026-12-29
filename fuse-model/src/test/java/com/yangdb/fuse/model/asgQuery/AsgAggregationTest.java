package com.yangdb.fuse.model.asgQuery;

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
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Order;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.*;

/** F18: the aggregate of a query survives the copies and the JSON a query goes through; lost, the rows would come back */
public class AsgAggregationTest {
    private static AsgAggregation aggregation() {
        return new AsgAggregation(Arrays.asList(Column.key("name", "p", "firstName"),
                new Column("n", Function.count, true, "d", null)),
                Collections.singletonList(new Order(1, true)), 2, 5L);
    }

    @Test
    public void testASavedQueryKeepsItsAggregation() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        AsgQuery query = new AsgQuery();
        query.setOnt("Dragons");
        query.setAggregation(aggregation());

        AsgAggregation read = mapper.readValue(mapper.writeValueAsString(query), AsgQuery.class).getAggregation();

        assertEquals("name", read.getColumns().get(0).getName());
        assertTrue(read.getColumns().get(0).isKey());
        assertEquals("p", read.getColumns().get(0).getTag());
        assertEquals("firstName", read.getColumns().get(0).getProperty());
        assertEquals(Function.count, read.getColumns().get(1).getFunction());
        assertTrue(read.getColumns().get(1).isDistinct());
        assertNull(read.getColumns().get(1).getProperty());
        assertEquals(1, read.getOrderBy().get(0).getColumn());
        assertTrue(read.getOrderBy().get(0).isDescending());
        assertEquals(2, read.getSkip());
        assertEquals(Long.valueOf(5), read.getLimit());
    }

    @Test
    public void testAQueryWithoutAnAggregateIsSavedWithoutTheField() throws Exception {
        assertFalse(new ObjectMapper().writeValueAsString(new AsgQuery()).contains("aggregation"));
    }

    @Test
    public void testStrippingOptionalsKeepsTheAggregation() {
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Person", "p")).build();
        query.setAggregation(aggregation());
        assertSame(query.getAggregation(), AsgQueryUtil.stripOptionals(query).getMainQuery().getAggregation());
    }

    @Test
    public void testABareCountIsSelectiveThoughItListsNothing() {
        AsgQuery query = new AsgQuery();
        assertFalse("RETURN *: everything is fetched", query.isSelective());
        query.setAggregation(aggregation());
        assertTrue(query.isSelective());
        query.setAggregation(null);
        query.getReturnSpec().put("p", Collections.singletonList("firstName"));
        assertTrue(query.isSelective());
    }
}
