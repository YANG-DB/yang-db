package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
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

import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgAggregation;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Order;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.budget.TraversalBudget.OnBreach;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.results.TableQueryResult;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.junit.Test;
import org.opensearch.cluster.metadata.MappingMetadata;
import org.opensearch.common.time.DateFormatter;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.*;

/** F18: the groups computed from the matches of {@code (p:Person)-[o:Own]->(d:Dragon)} */
public class AggregateCursorTest {
    private static final Column NAME = Column.key("name", "p", "firstName");
    private static final Column COUNT = new Column("n", Function.count, false, null, null);
    private static final List<Assignment<Entity, Relationship>> OWNERS = Arrays.asList(
            match("p1", "Ann", "d1", "red"), match("p1", "Ann", "d2", "red"), match("p2", "Bob", "d1", "red"),
            match("p3", null, "d3", null), match("p4", "Ann", "d3", null));

    //region Matches
    private static Assignment<Entity, Relationship> match(String person, Object name, String dragon, Object color) {
        Relationship own = new Relationship();
        own.setrID("o-" + person + "-" + dragon);
        own.setrType("Own");
        own.setrTag("o");
        return Assignment.Builder.instance().withEntity(entity("p", "Person", person, "firstName", name))
                .withEntity(entity("d", "Dragon", dragon, "color", color)).withRelationship(own).build();
    }

    private static Entity entity(String tag, String type, String id, String property, Object value) {
        Map<String, Property> properties = new HashMap<>();
        if (value != null) {
            properties.put(property, new Property(property, value));
        }
        return new Entity(new HashSet<>(Collections.singletonList(tag)), id, type, properties);
    }

    /** the matches of a query, {@code numResults} at a time, as the paths cursor returns them */
    private static class Matches implements Cursor<TraversalCursorContext> {
        Matches(List<Assignment<Entity, Relationship>> matches) {
            this.matches = matches;
        }

        @Override
        public AssignmentsQueryResult<Entity, Relationship> getNextResults(int numResults) {
            calls++;
            if (failure != null) {
                throw failure;
            }
            int from = read;
            read = Math.min(matches.size(), read + numResults);
            return new AssignmentsQueryResult<>(new ArrayList<>(matches.subList(from, read)));
        }

        @Override
        public TraversalCursorContext getContext() {
            return null;
        }

        @Override
        public int getActiveScrolls() {
            return 0;
        }

        @Override
        public boolean clearScrolls() {
            return true;
        }

        private final List<Assignment<Entity, Relationship>> matches;
        private int read;
        private int calls;
        private RuntimeException failure;
    }

    private static TraversalCursorContext context(AsgAggregation aggregation) {
        AsgQuery query = AsgQuery.Builder.start("q", "o").next(typed(1, "Person", "p")).next(rel(2, "Own", Rel.Direction.R, "o"))
                .next(typed(3, "Dragon", "d")).build();
        query.setAggregation(aggregation);
        QueryResource resource = new QueryResource(null, null, query, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "q1", "q", false, 77L, 60000), null);
        Ontology ontology = Ontology.OntologyBuilder.anOntology().withOnt("o").withProperties(new java.util.HashSet<>(Arrays.asList(
                new com.yangdb.fuse.model.ontology.Property("firstName", "firstName", "string"),
                new com.yangdb.fuse.model.ontology.Property("color", "color", "string")))).build();
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        Mockito.when(context.getQueryResource()).thenReturn(resource);
        Mockito.when(context.getOntology()).thenReturn(ontology);
        Mockito.when(context.getCursorId()).thenReturn("7");
        return context;
    }

    private static AsgAggregation aggregation(List<Order> order, long skip, Long limit, Column... columns) {
        return new AsgAggregation(Arrays.asList(columns), order, skip, limit);
    }

    private static AsgAggregation columns(Column... columns) {
        return aggregation(Collections.emptyList(), 0, null, columns);
    }

    private static AggregateCursor cursor(AsgAggregation aggregation, Matches matches, long maxGroups, long maxMatches) {
        return new AggregateCursor(context(aggregation), matches, maxGroups, maxMatches, new HashMap<>(), null);
    }

    private static BudgetScope scope(OnBreach onBreach) {
        return new BudgetScope(new TraversalBudget(null, null, null, null, onBreach)).forAggregate();
    }

    private static TableQueryResult run(AggregateCursor cursor, OnBreach onBreach, int pageSize) {
        return scope(onBreach).run(() -> cursor.getNextResults(pageSize));
    }

    private static TableQueryResult run(AsgAggregation aggregation, List<Assignment<Entity, Relationship>> matches) {
        return run(cursor(aggregation, new Matches(matches), 100, 100_000), OnBreach.truncate, 100);
    }

    private static String rows(AsgAggregation aggregation) {
        return run(aggregation, OWNERS).getRows().toString();
    }
    //endregion

    @Test
    public void testCountsTheMatchesOfEachGroupAndKeepsTheGroupWithoutAValue() {
        TableQueryResult table = run(columns(NAME, COUNT), OWNERS);
        assertEquals(Arrays.asList("name", "n"), table.getColumns());
        assertEquals("[[Ann, 3], [Bob, 1], [null, 1]]", table.getRows().toString());
        assertNull("complete, so no flag", table.getTruncated());
        assertEquals("q1", table.getQueryId());
        assertEquals("7", table.getCursorId());
        assertEquals(77L, table.getTimestamp());
    }

    @Test
    public void testTheColumnsKeepTheOrderOfTheReturn() {
        assertEquals("[[2, Ann, red], [1, Ann, null], [1, Bob, red], [1, null, null]]",
                rows(columns(COUNT, NAME, Column.key("color", "d", "color"))));
    }

    @Test
    public void testTheFormsOfCount() {
        assertEquals("matches, dragons, colors, different dragons, different colors, different relationships",
                "[[5, 5, 3, 3, 1, 5]]", rows(columns(COUNT,
                        new Column("d", Function.count, false, "d", null),
                        new Column("colors", Function.count, false, "d", "color"),
                        new Column("dragons", Function.count, true, "d", null),
                        new Column("differentColors", Function.count, true, "d", "color"),
                        new Column("rels", Function.count, true, "o", null))));
    }

    private static Column of(Function function, String property) {
        return new Column(function.name(), function, false, "d", property);
    }

    @Test
    public void testTheMeasuresOfAGroupLeaveOutTheMatchesWithoutAValue() {
        List<Assignment<Entity, Relationship>> owners = Arrays.asList(match("p1", "Ann", "d1", 5), match("p1", "Ann", "d2", "7"),
                match("p2", "Bob", "d1", 5), match("p3", null, "d3", null), match("p4", "Ann", "d3", null));
        AsgAggregation measures = columns(NAME, of(Function.sum, "color"), of(Function.avg, "color"), of(Function.min, "color"),
                of(Function.max, "color"), COUNT);
        assertEquals("one dragon counts for each of its owners", "[[Ann, 12, 6.0, 5, 7, 3], [Bob, 5, 5.0, 5, 5, 1], [null, 0, null, null, null, 1]]",
                run(cursorOf("int", measures, owners), OnBreach.truncate, 10).getRows().toString());
        AsgAggregation byAvg = aggregation(Collections.singletonList(new Order(1, true)), 1, 1L, NAME, of(Function.avg, "color"));
        assertEquals("null first, so SKIP takes it", "[[Ann, 6.0]]",
                run(cursorOf("int", byAvg, owners), OnBreach.truncate, 10).getRows().toString());
        assertEquals("[[0, null]]", run(cursorOf("int", columns(of(Function.sum, "color"), of(Function.max, "color")), Collections.emptyList()),
                OnBreach.truncate, 10).getRows().toString());
    }

    /** a cursor for which the dragons' color is of this type */
    private static AggregateCursor cursorOf(String type, AsgAggregation aggregation, List<Assignment<Entity, Relationship>> matches) {
        TraversalCursorContext context = context(aggregation);
        Mockito.when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology().withOnt("o").withProperties(new HashSet<>(Arrays.asList(
                new com.yangdb.fuse.model.ontology.Property("firstName", "firstName", "string"),
                new com.yangdb.fuse.model.ontology.Property("color", "color", type)))).build());
        return new AggregateCursor(context, new Matches(matches), 100, 100, new HashMap<>(), null);
    }

    @Test
    public void testElementsOfTwoTypesWithOneIdAreTwoElements() {
        Assignment<Entity, Relationship> person = Assignment.Builder.instance().withEntity(entity("p", "Person", "22", "x", null)).build();
        Assignment<Entity, Relationship> dragon = Assignment.Builder.instance().withEntity(entity("p", "Dragon", "22", "x", null)).build();
        assertEquals("[[2]]", run(columns(new Column("n", Function.count, true, "p", null)), Arrays.asList(person, dragon, person)).getRows().toString());
    }

    @Test
    public void testTheIdAndTheTypeOfAnElementAreKeys() {
        assertEquals("[[p1, Person, 2], [p2, Person, 1], [p3, Person, 1], [p4, Person, 1]]",
                rows(columns(Column.key("id", "p", "id"), Column.key("type", "p", "type"), COUNT)));
    }

    @Test
    public void testWithoutMatchesOnlyACountWithoutKeysHasARow() {
        assertEquals("[[0]]", run(columns(COUNT), Collections.emptyList()).getRows().toString());
        assertEquals("[[0]]", run(columns(new Column("n", Function.count, true, "d", null)), Collections.emptyList()).getRows().toString());
        TableQueryResult none = run(columns(NAME, COUNT), Collections.emptyList());
        assertEquals(0, none.getSize());
        assertEquals(Arrays.asList("name", "n"), none.getColumns());
    }

    @Test
    public void testOrderByAKeyOrACountPutsNullsLastAscendingAndFirstDescending() {
        assertEquals("[[Ann, 3], [Bob, 1], [null, 1]]", rows(aggregation(Collections.singletonList(new Order(0, false)), 0, null, NAME, COUNT)));
        assertEquals("[[null, 1], [Bob, 1], [Ann, 3]]", rows(aggregation(Collections.singletonList(new Order(0, true)), 0, null, NAME, COUNT)));
        assertEquals("the second item orders equal counts", "[[null, 1], [Bob, 1], [Ann, 3]]",
                rows(aggregation(Arrays.asList(new Order(1, false), new Order(0, true)), 0, null, NAME, COUNT)));
        assertEquals("[[Ann, 3], [Bob, 1], [null, 1]]", rows(aggregation(Collections.singletonList(new Order(1, true)), 0, null, NAME, COUNT)));
    }

    @Test
    public void testGroupsTheOrderLeavesEqualAreOrderedByTheirKeys() {
        List<Assignment<Entity, Relationship>> found = Arrays.asList(match("p1", null, "d1", null), match("p2", "Bob", "d1", null),
                match("p3", "Ann", "d1", null));
        assertEquals("without ORDER BY", "[[Ann, 1], [Bob, 1], [null, 1]]", run(columns(NAME, COUNT), found).getRows().toString());
        assertEquals("LIMIT takes the same groups whichever way they were counted", "[[Ann, 1]]", run(
                aggregation(Collections.singletonList(new Order(1, true)), 0, 1L, NAME, COUNT), found).getRows().toString());
    }

    @Test
    public void testSkipAndLimitApplyToTheGroupsAfterOrdering() {
        List<Order> byName = Collections.singletonList(new Order(0, false));
        assertEquals("[[Bob, 1]]", rows(aggregation(byName, 1, 1L, NAME, COUNT)));
        assertEquals("[]", rows(aggregation(byName, 3, null, NAME, COUNT)));
        assertEquals("[]", rows(aggregation(byName, 0, 0L, NAME, COUNT)));
        assertEquals("[[Ann, 3], [Bob, 1], [null, 1]]", rows(aggregation(byName, 0, Long.MAX_VALUE, NAME, COUNT)));
    }

    @Test
    public void testMatchesPastOneTraversalPageAreAllCounted() {
        List<Assignment<Entity, Relationship>> many = new ArrayList<>();
        for (int i = 0; i < 2 * AggregateCursor.TRAVERSAL_PAGE; i++) {
            many.add(match("p" + i, "n" + i % 2, "d", null));
        }
        assertEquals("[[n0, 1000], [n1, 1000]]", run(columns(NAME, COUNT), many).getRows().toString());
    }

    @Test
    public void testPagesAreReadFromTheGroupsOfTheFirstPage() {
        Matches matches = new Matches(OWNERS);
        AggregateCursor cursor = cursor(columns(NAME, COUNT), matches, 100, 100);
        assertEquals("[[Ann, 3], [Bob, 1]]", run(cursor, OnBreach.truncate, 2).getRows().toString());
        int calls = matches.calls;
        TableQueryResult last = run(cursor, OnBreach.truncate, 2);
        assertEquals("[[null, 1]]", last.getRows().toString());
        assertEquals(Arrays.asList("name", "n"), last.getColumns());
        assertTrue("a shorter page ends the cursor", cursor.isExhausted(2, last.getSize()));
        assertEquals(0, run(cursor, OnBreach.truncate, 2).getSize());
        assertEquals("the matches are read once", calls, matches.calls);
    }

    //region Limits
    @Test
    public void testPastMaxGroupsTheGroupsFoundAreCountedToTheEndAndEveryPageSaysWhatIsMissing() {
        AggregateCursor cursor = cursor(columns(NAME, COUNT), new Matches(OWNERS), 2, 100);
        TableQueryResult first = run(cursor, OnBreach.truncate, 1);
        TableQueryResult second = run(cursor, OnBreach.truncate, 1);
        assertEquals("Ann's last match comes after the cut", "[[Ann, 3]]", first.getRows().toString());
        assertEquals("[[Bob, 1]]", second.getRows().toString());
        for (TableQueryResult page : Arrays.asList(first, second)) {
            BudgetBreach flag = page.getTruncated();
            assertEquals(BudgetBreach.MAX_GROUPS, flag.getBudget());
            assertEquals(2, flag.getLimit());
            assertTrue(flag.getEffect(), flag.getEffect().startsWith("only the first 2 groups found are counted and the others are missing"));
            assertTrue(flag.getAlternatives().toString(), flag.getAlternatives().get(0).contains("raise fuse.aggregate.maxGroups"));
            assertTrue(flag.getAlternatives().toString(), flag.getAlternatives().toString().contains("WHERE"));
        }
        assertNull("exactly maxGroups groups are complete", run(cursor(columns(NAME, COUNT), new Matches(OWNERS), 3, 100),
                OnBreach.truncate, 10).getTruncated());
    }

    @Test
    public void testPastTheMatchesItCanTellFromRepeatsTheCountStopsAndSaysSo() {
        TableQueryResult table = run(cursor(columns(COUNT), new Matches(OWNERS), 100, 4), OnBreach.truncate, 10);
        assertEquals("[[4]]", table.getRows().toString());
        assertEquals(BudgetBreach.MAX_MATCHES, table.getTruncated().getBudget());
        assertTrue(table.getTruncated().getEffect().contains("each count can be too low, each sum, avg, min or max can be wrong"));
        assertTrue(table.getTruncated().getAlternatives().get(0).contains("fuse.cursor.distinctMatches.max"));
        assertNull(run(cursor(columns(COUNT), new Matches(OWNERS), 100, 5), OnBreach.truncate, 10).getTruncated());
    }

    @Test
    public void testABudgetThatStoppedTheTraversalAndTooManyGroupsAreBothExplained() {
        AggregateCursor cursor = cursor(columns(NAME, COUNT), new Matches(OWNERS), 1, 100);
        BudgetScope scope = scope(OnBreach.truncate);
        scope.breached(TraversalBudget.MAX_NODES, 9, "p");
        BudgetBreach flag = scope.run(() -> cursor.getNextResults(10)).getTruncated();
        assertEquals(TraversalBudget.MAX_NODES, flag.getBudget());
        assertEquals("p", flag.getHop());
        assertTrue(flag.getEffect().contains("not every match was read"));
        assertTrue(flag.getEffect().contains("only the first 1 groups"));
        assertTrue(flag.getAlternatives().get(0).startsWith("raise fuse.traversal.budget.maxNodes"));
        assertTrue(flag.getAlternatives().toString().contains("fuse.aggregate.maxGroups"));
    }

    @Test
    public void testACapThatOnlyFlagsMakesTheAnswerPartialToo() {
        BudgetScope scope = scope(OnBreach.truncate);
        scope.flag(BudgetBreach.DERIVED_VALUES, 10_000, "Airport");
        BudgetBreach flag = scope.run(() -> cursor(columns(COUNT), new Matches(OWNERS), 9, 9).getNextResults(10)).getTruncated();
        assertEquals(BudgetBreach.DERIVED_VALUES, flag.getBudget());
        assertEquals("this limit is not a setting", flag.getAlternatives().get(0));
    }

    @Test
    public void testWithOnBreachFailEveryLimitRefusesTheCall() {
        assertRefused(BudgetBreach.MAX_GROUPS, cursor(columns(NAME, COUNT), new Matches(OWNERS), 2, 100), scope(OnBreach.fail));
        assertRefused(BudgetBreach.MAX_MATCHES, cursor(columns(NAME, COUNT), new Matches(OWNERS), 100, 4), scope(OnBreach.fail));
        BudgetScope flagged = scope(OnBreach.fail);
        flagged.flag(BudgetBreach.DERIVED_VALUES, 10_000, "Airport");
        assertRefused(BudgetBreach.DERIVED_VALUES, cursor(columns(NAME, COUNT), new Matches(OWNERS), 100, 100), flagged);
    }

    private static void assertRefused(String budget, AggregateCursor cursor, BudgetScope scope) {
        for (int page = 0; page < 2; page++) { // asked again it is refused again: the matches read so far are gone
            try {
                scope.run(() -> cursor.getNextResults(10));
                fail("expected a refusal");
            } catch (BudgetExceededException e) {
                assertEquals(budget, e.getBreach().getBudget());
            }
        }
    }

    @Test
    public void testAfterAFailureTheRestOfTheMatchesIsNotCountedAsTheAnswer() {
        Matches matches = new Matches(OWNERS);
        matches.failure = new IllegalStateException("a search failed");
        AggregateCursor cursor = cursor(columns(COUNT), matches, 100, 100);
        for (int page = 0; page < 2; page++) {
            try {
                run(cursor, OnBreach.truncate, 10);
                fail("expected the failure");
            } catch (IllegalStateException e) {
                assertEquals("a search failed", e.getMessage());
            }
            matches.failure = null;
        }
        assertEquals(1, matches.calls);
    }

    @Test
    public void testMaxGroupsIsASettingWithADefaultAndACeiling() {
        assertEquals(10_000, AggregateCursor.maxGroups(ConfigFactory.empty()));
        assertEquals(5, AggregateCursor.maxGroups(ConfigFactory.parseString("fuse.aggregate.maxGroups=5")));
        assertEquals(10_000, AggregateCursor.maxGroups(ConfigFactory.parseString("fuse.aggregate.maxGroups=0")));
        assertEquals(65_535, AggregateCursor.maxGroups(ConfigFactory.parseString("fuse.aggregate.maxGroups=1000000")));
    }
    //endregion

    //region Factory
    @Test
    public void testAQueryWithoutAnAggregateGetsItsOwnCursor() {
        CursorFactory own = Mockito.mock(CursorFactory.class);
        Matches cursor = new Matches(OWNERS);
        Mockito.when(own.createCursor(Mockito.any())).thenReturn(cursor);
        assertSame(cursor, new AggregateCursor.Factory(own, 10).createCursor(context(null)));
    }

    private static GraphElementSchemaProvider schema(String... indices) {
        GraphVertexSchema person = Mockito.mock(GraphVertexSchema.class);
        Mockito.when(person.getIdField()).thenReturn(Optional.empty());
        Mockito.when(person.getIndexPartitions()).thenReturn(Optional.of(new StaticIndexPartitions(Arrays.asList(indices))));
        GraphElementSchemaProvider schema = Mockito.mock(GraphElementSchemaProvider.class);
        Mockito.when(schema.getVertexSchemas("Person")).thenReturn(Collections.singletonList(person));
        Mockito.when(schema.getVertexSchemas()).thenReturn(Collections.singletonList(person));
        Mockito.when(schema.getEdgeSchemas(Mockito.anyString())).thenReturn(Collections.emptyList());
        return schema;
    }

    /** the mappings of this many concrete indices */
    private static List<MappingMetadata> mappings(int indices) {
        return Collections.nCopies(indices, new MappingMetadata("_doc", new HashMap<>()));
    }

    @Test
    public void testOnlyOneSearchOfOneIndexIsReadWithoutTheLimitOnMatches() {
        EntityOp person = new EntityOp(new AsgEBase<>(new ETyped(1, "p", "Person", 0)));
        Plan node = new Plan(person);
        assertTrue(AggregateCursor.readsEachMatchOnce(node, schema("person"), mappings(1)));
        assertFalse("one id in two indices is one node",
                AggregateCursor.readsEachMatchOnce(node, schema("person-1", "person-2"), mappings(2)));
        assertFalse("an alias or a pattern of two indices",
                AggregateCursor.readsEachMatchOnce(node, schema("people"), mappings(2)));
        assertFalse("a derived entity has no index", AggregateCursor.readsEachMatchOnce(node, schema(), mappings(0)));
        GraphElementSchemaProvider byField = schema("person");
        Mockito.when(byField.getVertexSchemas("Person").iterator().next().getIdField()).thenReturn(Optional.of("ssn"));
        assertFalse("a field used as the id may repeat", AggregateCursor.readsEachMatchOnce(node, byField, mappings(1)));
        Plan hop = new Plan(person, new RelationOp(new AsgEBase<>(new Rel(2, "Own", Rel.Direction.R, null, 0))), person);
        assertFalse(AggregateCursor.readsEachMatchOnce(hop, schema("person"), mappings(1)));
    }

    private static MappingMetadata mapping(String field, String type, String format) {
        Map<String, Object> definition = new HashMap<>();
        definition.put("type", type);
        if (format != null) {
            definition.put("format", format);
        }
        return new MappingMetadata("_doc", Collections.singletonMap("properties", Collections.singletonMap(field, definition)));
    }

    @Test
    public void testDatesAreReadInTheOneFormatTheIndicesAgreeOn() {
        Set<String> born = Collections.singleton("born");
        assertEquals("yyyy", AggregateCursor.stored(born, Arrays.asList(mapping("born", "date", "yyyy"), mapping("other", "date", null)))
                .get("born").dates().pattern());
        assertEquals("OpenSearch's default", "strict_date_optional_time||epoch_millis",
                AggregateCursor.stored(born, Arrays.asList(mapping("born", "date", null))).get("born").dates().pattern());
        assertTrue("two formats", AggregateCursor.stored(born,
                Arrays.asList(mapping("born", "date", "yyyy"), mapping("born", "date", null))).isEmpty());
        assertTrue("not a date field", AggregateCursor.stored(born, Arrays.asList(mapping("born", "keyword", null))).isEmpty());
        assertTrue("not mapped", AggregateCursor.stored(born, Collections.emptyList()).isEmpty());
    }

    @Test
    public void testAFieldOfWholeNumbersInEveryIndexIsKnown() {
        Set<String> power = Collections.singleton("power");
        assertTrue(AggregateCursor.stored(power, Arrays.asList(mapping("power", "integer", null), mapping("power", "long", null)))
                .get("power").whole());
        assertTrue("one index holds fractions", AggregateCursor.stored(power,
                Arrays.asList(mapping("power", "integer", null), mapping("power", "double", null))).isEmpty());
    }

    /** the table over dragons whose color, a property the ontology calls a float, is in indices with these mappings */
    private static String floats(AsgAggregation aggregation, List<MappingMetadata> mappings, Object... colors) {
        TraversalCursorContext context = context(aggregation);
        Mockito.when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology().withOnt("o").withProperties(
                Collections.singleton(new com.yangdb.fuse.model.ontology.Property("color", "color", "float"))).build());
        List<Assignment<Entity, Relationship>> matches = new ArrayList<>();
        for (Object color : colors) {
            matches.add(match("p" + matches.size(), null, "d" + matches.size(), color));
        }
        return run(new AggregateCursor(context, new Matches(matches), 100, 100,
                AggregateCursor.stored(Collections.singleton("color"), mappings), null), OnBreach.truncate, 100).getRows().toString();
    }

    @Test
    public void testAFloatOfTheOntologyIsRoundedTo32BitsOnlyIfTheIndicesMayHoldItSo() {
        AsgAggregation measures = columns(new Column("s", Function.sum, false, "d", "color"), new Column("a", Function.avg, false, "d", "color"),
                new Column("min", Function.min, false, "d", "color"), new Column("max", Function.max, false, "d", "color"),
                new Column("n", Function.count, true, "d", "color"));
        Object[] colors = {16777216, 16777217, "16777217"}; // 2^24 + 1 is no 32-bit decimal
        String rounded = "[[5.0331648E7, 1.6777216E7, 1.6777216E7, 1.6777216E7, 1]]";
        String exact = "[[5.033165E7, 1.6777216666666668E7, 1.6777216E7, 1.6777217E7, 2]]";
        for (String type : Arrays.asList("double", "scaled_float", "unsigned_long", "long", "integer")) {
            assertEquals(type, exact, floats(measures, Arrays.asList(mapping("color", type, null)), colors));
        }
        for (String type : Arrays.asList("float", "half_float", "keyword")) {
            assertEquals(type, rounded, floats(measures, Arrays.asList(mapping("color", type, null)), colors));
        }
        assertEquals("not mapped", rounded, floats(measures, Collections.emptyList(), colors));
        assertEquals("one index holds 32 bits", rounded,
                floats(measures, Arrays.asList(mapping("color", "double", null), mapping("color", "float", null)), colors));
        assertEquals("two ways to hold it", rounded,
                floats(measures, Arrays.asList(mapping("color", "double", null), mapping("color", "long", null)), colors));
        assertEquals("keys", "[[1.6777216E7, 1], [1.6777217E7, 2]]",
                floats(columns(Column.key("color", "d", "color"), COUNT), Arrays.asList(mapping("color", "double", null)), colors));
        assertEquals("a number past the range of 32 bits", "[[1.0E39]]",
                floats(columns(new Column("s", Function.sum, false, "d", "color")), Arrays.asList(mapping("color", "double", null)), 1e39));
    }

    @Test
    public void testADateKeyUsesTheFormatOfItsIndex() {
        AsgAggregation byColor = columns(Column.key("color", "d", "color"), COUNT);
        TraversalCursorContext context = context(byColor);
        Mockito.when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology().withOnt("o").withProperties(
                Collections.singleton(new com.yangdb.fuse.model.ontology.Property("color", "color", "date"))).build());
        AggregateCursor cursor = new AggregateCursor(context, new Matches(Arrays.asList(match("p1", null, "d1", "2020"))), 10, 10,
                Collections.singletonMap("color", new AggregateValue.Stored(DateFormatter.forPattern("yyyy"), false)), null);
        assertEquals("[[2020-01-01T00:00:00.000Z, 1]]", run(cursor, OnBreach.truncate, 10).getRows().toString());
    }

    @Test
    public void testTheRelationshipsOfOneDocumentWithAnArrayOfIdsAreDifferent() {
        Assignment<Entity, Relationship> first = match("o1", null, "d1", null);
        Assignment<Entity, Relationship> second = match("o1", null, "d2", null);
        for (Assignment<Entity, Relationship> match : Arrays.asList(first, second)) {
            Relationship relationship = match.getRelationships().get(0);
            relationship.setrID("Own:doc1");
            relationship.seteID1("o1");
            relationship.seteID2(match.getEntities().stream().filter(e -> e.geteTag().contains("d")).findFirst().get().geteID());
        }
        assertEquals("[[2]]", run(columns(new Column("n", Function.count, true, "o", null)), Arrays.asList(first, second, first))
                .getRows().toString());
    }

    @Test
    public void testAPlainScanMayCountMoreThanMaxNodesOverItsPages() {
        // Q68: paging the same rows is not stopped by maxNodes either
        List<Assignment<Entity, Relationship>> rows = Collections.nCopies(2500, OWNERS.get(0));
        Matches scan = new Matches(rows) {
            @Override
            public AssignmentsQueryResult<Entity, Relationship> getNextResults(int numResults) {
                AssignmentsQueryResult<Entity, Relationship> page = super.getNextResults(numResults);
                BudgetScope.current().nodes("p", page.getAssignments().iterator()).forEachRemaining(node -> { });
                return page;
            }
        };
        BudgetScope scope = new BudgetScope(new TraversalBudget(1500L, null, null, null, OnBreach.truncate), true).forAggregate();
        TableQueryResult table = scope.run(() -> cursor(columns(COUNT), scan, 10, 100_000).getNextResults(10));
        assertEquals("[[2500]]", table.getRows().toString());
        assertNull(table.getTruncated());
    }
    //endregion
}
