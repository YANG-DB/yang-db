package com.yangdb.fuse.asg.translator.cypher;

/*-
 * #%L
 * fuse-asg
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

import com.yangdb.fuse.model.asgQuery.AsgAggregation;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/** F18: every accepted form of a RETURN with an aggregate, and the message of every refused one */
public class CypherAggregateTranslatorTest {
    private static final String PATTERN = "MATCH (p:Person)-[r:own]->(d:Dragon) ";
    private CypherTranslator translator;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
    }

    private AsgQuery translate(String cypher) {
        return translator.translate(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, "Dragons"));
    }

    private AsgAggregation aggregation(String ret) {
        return translate(PATTERN + ret).getAggregation();
    }

    private static void assertColumn(Column column, String name, Function function, boolean distinct, String tag, String property) {
        assertEquals(name, column.getName());
        assertEquals(function, column.getFunction());
        assertEquals(distinct, column.isDistinct());
        assertEquals(tag, column.getTag());
        assertEquals(property, column.getProperty());
    }

    private static List<String> names(AsgAggregation aggregation) {
        return aggregation.getColumns().stream().map(Column::getName).collect(Collectors.toList());
    }

    private static String order(AsgAggregation aggregation) {
        return aggregation.getOrderBy().stream().map(o -> o.getColumn() + (o.isDescending() ? " desc" : ""))
                .collect(Collectors.joining(", "));
    }

    @Test
    public void testAReturnWithoutAnAggregateHasNoAggregation() {
        assertNull(aggregation("RETURN *"));
        assertNull(aggregation("RETURN p.firstName"));
    }

    @Test
    public void testABareCountListsNothingToFetch() {
        AsgQuery query = translate(PATTERN + "RETURN count(*)");
        assertColumn(query.getAggregation().getColumns().get(0), "count(*)", Function.count, false, null, null);
        assertTrue(query.getReturnSpec().isEmpty());
        assertTrue("so nothing is fetched, not everything", query.isSelective());
        assertEquals(0, query.getAggregation().getSkip());
        assertNull(query.getAggregation().getLimit());
    }

    @Test
    public void testEveryItemThatIsNoAggregateIsAKeyAndTheOrderOfTheReturnIsKept() {
        AsgQuery query = translate(PATTERN + "RETURN p.firstName AS name, count(*) AS n, d.name");
        List<Column> columns = query.getAggregation().getColumns();
        assertColumn(columns.get(0), "name", null, false, "p", "firstName");
        assertColumn(columns.get(1), "n", Function.count, false, null, null);
        assertColumn(columns.get(2), "d.name", null, false, "d", "name");
        assertEquals(Collections.singletonList("firstName"), query.getReturnSpec().get("p"));
        assertEquals(Collections.singletonList("name"), query.getReturnSpec().get("d"));
        assertNull(query.getReturnSpec().get("r"));
    }

    @Test
    public void testTheFormsOfCount() {
        AsgQuery query = translate(PATTERN + "RETURN count(d), COUNT(d.name) AS named, count(DISTINCT p) AS owners, "
                + "count(DISTINCT d.name) AS names, count(r) AS rels");
        List<Column> columns = query.getAggregation().getColumns();
        assertColumn(columns.get(0), "count(d)", Function.count, false, "d", null);
        assertColumn(columns.get(1), "named", Function.count, false, "d", "name");
        assertColumn(columns.get(2), "owners", Function.count, true, "p", null);
        assertColumn(columns.get(3), "names", Function.count, true, "d", "name");
        assertColumn(columns.get(4), "rels", Function.count, false, "r", null);
        assertEquals("an element counted once needs its id, not its properties", Collections.singletonList("id"), query.getReturnSpec().get("p"));
        assertEquals(Collections.singletonList("name"), query.getReturnSpec().get("d"));
        assertNull("counted as a match", query.getReturnSpec().get("r"));
    }

    @Test
    public void testOrderByTakesAnAliasOrTheSameTextAndSkipAndLimitAreKept() {
        AsgAggregation byAlias = aggregation("RETURN p.firstName, count(*) AS n ORDER BY n DESC, p.firstName SKIP 5 LIMIT 10");
        assertEquals("1 desc, 0", order(byAlias));
        assertEquals(5, byAlias.getSkip());
        assertEquals(Long.valueOf(10), byAlias.getLimit());
        assertEquals("1 desc", order(aggregation("RETURN p.firstName, count(*) ORDER BY count(*) DESC")));
        assertEquals("an aliased item by its own text", "1", order(aggregation("RETURN p.firstName, count(d) AS n ORDER BY count(d)")));
        assertEquals(Long.valueOf(0), aggregation("RETURN count(*) LIMIT 0").getLimit());
        assertEquals("one too large for 64 bits is no limit", Long.valueOf(Long.MAX_VALUE),
                aggregation("RETURN count(*) LIMIT 99999999999999999999").getLimit());
    }

    @Test
    public void testAPatternOfSeveralHopsIsCountedToo() {
        AsgAggregation aggregation = translate("MATCH (p:Person)-[:own]->(d:Dragon)-[:fire]->(e:Dragon) "
                + "RETURN p.id, count(DISTINCT e) AS targets").getAggregation();
        assertEquals(Arrays.asList("p.id", "targets"), names(aggregation));
    }

    private void assertRefused(String cypher, String... mentions) {
        try {
            translate(cypher);
            fail("expected a refusal for " + cypher);
        } catch (FuseError.FuseErrorException e) {
            assertTrue("HTTP 400", e.getError() instanceof FuseError.Refusal);
            assertEquals("Unsupported Cypher RETURN", e.getError().getErrorCode());
            for (String mention : mentions) {
                assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(mention));
            }
        }
    }

    private void assertReturnRefused(String ret, String... mentions) {
        assertRefused(PATTERN + ret, mentions);
    }

    @Test
    public void testSumAvgMinAndMaxTakeAPropertyAndFetchIt() {
        AsgQuery query = translate(PATTERN + "RETURN p.id, sum(p.height) AS total, AVG(p.height), min(p.birthDate) AS oldest, max(DISTINCT p.height) AS top "
                + "ORDER BY avg(p.height) DESC");
        List<Column> columns = query.getAggregation().getColumns();
        assertColumn(columns.get(1), "total", Function.sum, false, "p", "height");
        assertColumn(columns.get(2), "AVG(p.height)", Function.avg, false, "p", "height");
        assertColumn(columns.get(3), "oldest", Function.min, false, "p", "birthDate");
        assertColumn(columns.get(4), "top", Function.max, false, "p", "height");
        assertEquals("2 desc", order(query.getAggregation()));
        assertEquals("each property once", Arrays.asList("id", "height", "birthDate"), query.getReturnSpec().get("p"));
    }

    @Test
    public void testAPropertyThatCanNotBeAddedOrComparedIsRefusedWithItsType() {
        assertReturnRefused("RETURN sum(d.name)", "'sum(d.name)' is not supported: sum needs a number", "'name' is string");
        assertReturnRefused("RETURN avg(p.birthDate)", "avg needs a number, and the type of 'birthDate' is date");
        assertReturnRefused("RETURN min(p.firstName)", "min needs a number or a date, and the type of 'firstName' is string");
        assertReturnRefused("RETURN max(p.gender)", "max needs a number or a date");
        assertReturnRefused("RETURN sum(d.id)", "'id' is string");
        assertReturnRefused("RETURN max(r.startDate), sum(r.startDate)", "'sum(r.startDate)' is not supported: sum needs a number, and");
        assertReturnRefused("RETURN sum(d.nonsense)", "no property 'nonsense'");
        assertReturnRefused("RETURN sum(d)", "sum takes a property of a pattern variable, such as sum(p.age)");
        assertReturnRefused("RETURN max(p.height * 2)", "max takes a property");
        assertReturnRefused("RETURN sum(DISTINCT p.height)", "'sum(DISTINCT p.height)' is not supported: only count takes DISTINCT");
        assertReturnRefused("RETURN avg(DISTINCT p.height)", "'avg(DISTINCT p.height)' is not supported");
    }

    @Test
    public void testOtherAggregatesAreRefusedByName() {
        for (String aggregate : new String[]{"collect(d.name)", "stDev(d.power)", "percentileCont(d.power, 0.5)"}) {
            assertReturnRefused("RETURN p.id, " + aggregate, "the aggregate '", aggregate.substring(0, aggregate.indexOf('(')),
                    "only count, sum, avg, min and max are");
        }
    }

    @Test
    public void testExpressionsAreRefused() {
        assertReturnRefused("RETURN count(*) + 1", "an expression on an aggregate", "compute the rest yourself");
        assertReturnRefused("RETURN count(d.power * 2)", "count a pattern variable or a property of one");
        assertReturnRefused("RETURN d.power + 1, count(*)", "the grouping key 'd.power + 1'");
        assertReturnRefused("RETURN p.id, distinct(d), count(*)", "the grouping key");
    }

    @Test
    public void testAWholeElementAsAKeyIsRefusedWithTheWayAround() {
        assertReturnRefused("RETURN p, count(*)", "grouping by the whole element 'p'", "RETURN p.id, count(*)");
    }

    @Test
    public void testTheRestOfTheReturnIsRefusedWithAnAggregate() {
        assertReturnRefused("RETURN *, count(*)", "RETURN * can't be combined with an aggregate");
        assertReturnRefused("RETURN DISTINCT p.firstName, count(*)", "RETURN DISTINCT can't be combined");
        assertReturnRefused("RETURN p.firstName AS n, count(*) AS n", "two columns are named 'n'");
        assertReturnRefused("RETURN p.firstName, count(*) ORDER BY p.lastName", "ORDER BY 'p.lastName' is not a returned column");
        assertReturnRefused("RETURN p.firstName, count(*) AS n ORDER BY n + 1", "is not a returned column");
        assertReturnRefused("RETURN count(*) AS n ORDER BY search.score(d) DESC", "a group has no score");
        assertReturnRefused("RETURN count(*) SKIP $s", "SKIP must be an integer number");
        assertReturnRefused("RETURN count(*) LIMIT 1 + 1", "LIMIT must be an integer number");
    }

    @Test
    public void testUnknownPropertiesAndPathVariablesAreRefused() {
        assertReturnRefused("RETURN d.nonsense, count(*)", "no property 'nonsense'");
        assertReturnRefused("RETURN count(d.nonsense)", "no property 'nonsense'");
        assertRefused("MATCH x = (p:Person)-[r:own]->(d:Dragon) RETURN count(x)", "path variable 'x'");
    }

    @Test
    public void testPatternsThatNeedTheirOwnCheckAreRefused() {
        assertRefused("MATCH (a:Person)-[k:know]->(b:Person) WHERE count(k) > 2 RETURN count(*)", "count(...) in the WHERE");
        assertRefused("MATCH (a:Person)-[:know*1..2]->(b:Person) WHERE a.firstName = 'x' RETURN count(*)", "variable-length");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person)) WHERE a.firstName = 'x' AND b.firstName = 'y' "
                + "RETURN count(*)", "shortestPath()");
    }
}
