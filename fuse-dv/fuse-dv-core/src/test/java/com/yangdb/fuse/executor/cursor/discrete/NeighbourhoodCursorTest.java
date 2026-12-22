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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.NeighbourhoodQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest.Aggregate;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest.Knn;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest.Text;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.lucene.search.TotalHits;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.core.common.bytes.BytesArray;
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchHits;
import org.opensearch.search.aggregations.Aggregation;
import org.opensearch.search.aggregations.Aggregations;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.metrics.Stats;
import org.opensearch.search.builder.SearchSourceBuilder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * F29: the neighbourhood cursor collects the distinct ids a traversal reached under one tag and sends one search with
 * them as a filter: text, knn or an aggregation. The request is checked against the query and the schema first.
 */
public class NeighbourhoodCursorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** (A:Person)-[B:own]->(C:Dragon) */
    private static AsgQuery ownsDragon() {
        return start("q", "Dragons")
                .next(typed(1, "Person", "A"))
                .next(rel(2, "own", Rel.Direction.R, "B"))
                .next(typed(3, "Dragon", "C"))
                .build();
    }

    private static GraphElementSchemaProvider schema() {
        GraphVertexSchema dragon = new GraphVertexSchema.Impl("Dragon", new StaticIndexPartitions("dragon"), Arrays.asList(
                new GraphElementPropertySchema.Impl("name", "string", Collections.singletonList(
                        new GraphElementPropertySchema.ExactIndexingSchema.Impl("name.keyword"))),
                new GraphElementPropertySchema.Impl("power", "int"),
                new GraphElementPropertySchema.Impl("color", "string"),
                new GraphElementPropertySchema.Impl("embedding", "knn_vector")));
        GraphVertexSchema person = new GraphVertexSchema.Impl("Person", new StaticIndexPartitions("person"),
                Collections.singletonList(new GraphElementPropertySchema.Impl("name", "string")));
        return new GraphElementSchemaProvider.Impl(Arrays.asList(dragon, person), Collections.emptyList());
    }

    private static CreateNeighbourhoodCursorRequest request() {
        return new CreateNeighbourhoodCursorRequest().withTag("C");
    }

    private static NeighbourhoodCursor.Target target(CreateNeighbourhoodCursorRequest request) {
        return NeighbourhoodCursor.Target.resolve(request, ownsDragon(), null, schema());
    }

    // ------------------------------------------------------------------ a traversal that hands out prepared rows

    /** hands out prepared pages of rows, as a paths cursor would */
    private static final class PagesCursor implements Cursor<TraversalCursorContext> {
        @SafeVarargs
        PagesCursor(List<Assignment<Entity, Relationship>>... pages) {
            this.pages = new ArrayDeque<>(Arrays.asList(pages));
            this.context = Mockito.mock(TraversalCursorContext.class);
            Mockito.when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        }

        @Override
        public QueryResultBase getNextResults(int numResults) {
            calls++;
            if (failure != null) {
                throw failure;
            }
            return new AssignmentsQueryResult<>(pages.isEmpty() ? Collections.emptyList() : pages.poll());
        }

        @Override
        public TraversalCursorContext getContext() {
            return context;
        }

        @Override
        public int getActiveScrolls() {
            return 0;
        }

        @Override
        public boolean clearScrolls() {
            return true;
        }

        private final Deque<List<Assignment<Entity, Relationship>>> pages;
        private final TraversalCursorContext context;
        private RuntimeException failure;
        private int calls;
    }

    /** one row: the person p1 owning the dragon */
    private static Assignment<Entity, Relationship> owns(String dragon) {
        return Assignment.Builder.instance()
                .withEntity(Entity.Builder.instance().withETag("A").withEType("Person").withEID("p1").build())
                .withEntity(Entity.Builder.instance().withETag("C").withEType("Dragon").withEID(dragon).build())
                .build();
    }

    private static List<Assignment<Entity, Relationship>> rows(String... dragons) {
        return Arrays.stream(dragons).map(NeighbourhoodCursorTest::owns).collect(Collectors.toList());
    }

    /** records each search and answers with the given response */
    private static final class Recorder implements NeighbourhoodCursor.Search {
        Recorder(SearchResponse response) {
            this.response = response;
        }

        @Override
        public SearchResponse run(String[] indices, SearchSourceBuilder source) {
            this.indices.add(Arrays.asList(indices));
            this.sources.add(json(source));
            return response;
        }

        private final SearchResponse response;
        final List<List<String>> indices = new ArrayList<>();
        final List<JsonNode> sources = new ArrayList<>();
    }

    private static JsonNode json(SearchSourceBuilder source) {
        try {
            return MAPPER.readTree(source.toString());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static SearchResponse response(long total, Aggregations aggregations, SearchHit... hits) {
        SearchResponse response = Mockito.mock(SearchResponse.class);
        Mockito.when(response.getHits()).thenReturn(new SearchHits(hits, new TotalHits(total, TotalHits.Relation.EQUAL_TO), 1f));
        Mockito.when(response.getAggregations()).thenReturn(aggregations);
        return response;
    }

    private static SearchHit hit(String id, float score, String source) {
        SearchHit hit = new SearchHit(0, id, null, null);
        hit.score(score);
        hit.sourceRef(new BytesArray(source));
        return hit;
    }

    private static NeighbourhoodCursor cursor(PagesCursor rows, CreateNeighbourhoodCursorRequest request, long maxIds,
                                              TraversalBudget.OnBreach onBreach, NeighbourhoodCursor.Search search) {
        return new NeighbourhoodCursor(rows, request, target(request), maxIds, onBreach, search);
    }

    /** the ids of an ids filter, sorted (the filter is a set) */
    private static List<String> filterIds(JsonNode ids) {
        List<String> out = new ArrayList<>();
        ids.get("ids").get("values").forEach(v -> out.add(v.asText()));
        Collections.sort(out);
        return out;
    }

    /** the ids filter of a bool query (text, or no search) */
    private static List<String> boolFilterIds(JsonNode source) {
        return filterIds(source.get("query").get("bool").get("filter").get(0));
    }

    // ------------------------------------------------------------------ the filter from the reached ids

    @Test
    public void testNoReachedNodeSendsNoSearchAndAnswersEmpty() {
        Recorder search = new Recorder(null);
        NeighbourhoodQueryResult page = cursor(new PagesCursor(), request().withText(new Text("name", "x")), 100, null, search)
                .getNextResults(10);
        assertTrue("no search for an empty neighbourhood", search.sources.isEmpty());
        assertEquals(0, page.getReached());
        assertEquals(0, page.getTotal());
        assertTrue(page.getHits().isEmpty());
        assertNull(page.getTruncated());
        assertEquals("C", page.getTag());
        assertEquals("Dragon", page.getType());
    }

    @Test
    public void testNoReachedNodeStillAnswersAnEmptyAggregation() {
        NeighbourhoodQueryResult page = cursor(new PagesCursor(), request().withAggregate(new Aggregate("color", 5)), 100,
                null, new Recorder(null)).getNextResults(10);
        assertEquals("color", page.getAggregation().getField());
        assertTrue(page.getAggregation().getValues().isEmpty());
    }

    @Test
    public void testOneReachedNodeIsTheFilter() {
        Recorder search = new Recorder(response(1, null, hit("d1", 0f, "{\"name\":\"Balerion\"}")));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1")), request(), 100, null, search).getNextResults(10);
        assertEquals(Collections.singletonList("d1"), boolFilterIds(search.sources.get(0)));
        assertEquals(Collections.singletonList(Collections.singletonList("dragon")), search.indices);
        assertEquals(1, page.getReached());
    }

    @Test
    public void testManyReachedNodesAreTheFilter() {
        Recorder search = new Recorder(response(0, null));
        cursor(new PagesCursor(rows("d3", "d1", "d2")), request(), 100, null, search).getNextResults(10);
        assertEquals(Arrays.asList("d1", "d2", "d3"), boolFilterIds(search.sources.get(0)));
    }

    @Test
    public void testNodeReachedTwiceIsCountedOnce() {
        Recorder search = new Recorder(response(0, null));
        // d1 is reached on two rows of one page and again on the next page (two paths to it)
        List<Assignment<Entity, Relationship>> full = new ArrayList<>(rows("d1", "d2", "d1"));
        while (full.size() < NeighbourhoodCursor.TRAVERSAL_PAGE) {
            full.add(owns("d2"));
        }
        PagesCursor rows = new PagesCursor(full, rows("d1", "d3"));
        NeighbourhoodQueryResult page = cursor(rows, request(), 100, null, search).getNextResults(10);
        assertEquals(Arrays.asList("d1", "d2", "d3"), boolFilterIds(search.sources.get(0)));
        assertEquals(3, page.getReached());
        assertEquals("the traversal is read until a page is short", 2, rows.calls);
    }

    @Test
    public void testOnlyTheTagsNodesAreTheFilter() {
        Recorder search = new Recorder(response(0, null));
        cursor(new PagesCursor(rows("d1")), request(), 100, null, search).getNextResults(10);
        assertFalse("the person of the row is not in the dragons' filter", boolFilterIds(search.sources.get(0)).contains("p1"));
    }

    @Test
    public void testExactlyMaxIdsNodesAreNotTruncated() {
        Recorder search = new Recorder(response(0, null));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2", "d1")), request(), 2,
                TraversalBudget.OnBreach.fail, search).getNextResults(10);
        assertEquals(2, page.getReached());
        assertNull(page.getTruncated());
    }

    @Test
    public void testMoreThanMaxIdsNodesFailNamingMaxIdsAndTheTag() {
        Recorder search = new Recorder(response(0, null));
        try {
            cursor(new PagesCursor(rows("d1", "d2", "d3")), request(), 2, TraversalBudget.OnBreach.fail, search).getNextResults(10);
            fail("over the cap with onBreach fail is refused");
        } catch (BudgetExceededException e) {
            assertEquals(BudgetBreach.MAX_IDS, e.getBreach().getBudget());
            assertEquals(2, e.getBreach().getLimit());
            assertEquals("C", e.getBreach().getHop());
            assertTrue(e.getMessage(), e.getMessage().contains("maxIds=2"));
        }
        assertTrue("no search once refused", search.sources.isEmpty());
    }

    @Test
    public void testMoreThanMaxIdsNodesWithoutOnBreachFail() {
        // no onBreach given anywhere: fail, as the traversal budgets
        try {
            cursor(new PagesCursor(rows("d1", "d2", "d3")), request(), 2, null, new Recorder(null)).getNextResults(10);
            fail("refused");
        } catch (BudgetExceededException e) {
            assertEquals(BudgetBreach.MAX_IDS, e.getBreach().getBudget());
        }
    }

    @Test
    public void testMoreThanMaxIdsNodesTruncateToTheFirstReachedAndFlagIt() {
        Recorder search = new Recorder(response(0, null));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2", "d2", "d3", "d4")), request(), 2,
                TraversalBudget.OnBreach.truncate, search).getNextResults(10);
        assertEquals(Arrays.asList("d1", "d2"), boolFilterIds(search.sources.get(0)));
        assertEquals(2, page.getReached());
        assertEquals(BudgetBreach.MAX_IDS, page.getTruncated().getBudget());
        assertEquals(2, page.getTruncated().getLimit());
        assertEquals("C", page.getTruncated().getHop());
    }

    // ------------------------------------------------------------------ text, knn and aggregation

    @Test
    public void testTextWithAFieldIsAMatchInsideTheNeighbourhood() {
        Recorder search = new Recorder(response(1, null, hit("d1", 2.5f, "{\"name\":\"Evert Vermithrax\"}")));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2")),
                request().withText(new Text("name", "Vermithrax")), 100, null, search).getNextResults(20);
        JsonNode source = search.sources.get(0);
        assertEquals(Arrays.asList("d1", "d2"), boolFilterIds(source));
        assertEquals("Vermithrax", source.get("query").get("bool").get("must").get(0).get("match").get("name").get("query").asText());
        assertEquals(20, source.get("size").asInt());
        assertEquals(1, page.getTotal());
        assertEquals("d1", page.getHits().get(0).getId());
        assertEquals(Float.valueOf(2.5f), page.getHits().get(0).getScore());
        assertEquals("Evert Vermithrax", page.getHits().get(0).getProperties().get("name"));
    }

    @Test
    public void testTextWithoutAFieldIsAQueryStringInsideTheNeighbourhood() {
        Recorder search = new Recorder(response(0, null));
        cursor(new PagesCursor(rows("d1")), request().withText(new Text(null, "name:Ver*")), 100, null, search).getNextResults(10);
        JsonNode source = search.sources.get(0);
        assertEquals(Collections.singletonList("d1"), boolFilterIds(source));
        assertEquals("name:Ver*", source.get("query").get("bool").get("must").get(0).get("query_string").get("query").asText());
    }

    @Test
    public void testKnnFindsTheKNearestInsideTheNeighbourhood() {
        Recorder search = new Recorder(response(9, null, hit("d2", 0.9f, "{\"name\":\"b\"}"), hit("d1", 0.5f, "{\"name\":\"a\"}")));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2", "d3")),
                request().withKnn(new Knn("embedding", Arrays.asList(1f, 0f), 2)), 100, null, search).getNextResults(50);
        JsonNode source = search.sources.get(0);
        JsonNode knn = source.get("query").get("knn").get("embedding");
        assertEquals(2, knn.get("k").asInt());
        assertEquals(2, knn.get("vector").size());
        assertEquals(Arrays.asList("d1", "d2", "d3"), filterIds(knn.get("filter")));
        assertEquals("the hits are the k nearest, not the page size", 2, source.get("size").asInt());
        assertEquals("the vector is not sent back", "embedding", source.get("_source").get("excludes").get(0).asText());
        assertEquals(Arrays.asList("d2", "d1"), page.getHits().stream().map(NeighbourhoodQueryResult.Hit::getId).collect(Collectors.toList()));
        assertEquals("knn's total is the hits returned", 2, page.getTotal());
    }

    @Test
    public void testAggregationOfATextFieldCountsItsKeywordValues() {
        Terms values = Mockito.mock(Terms.class);
        Mockito.when(values.getName()).thenReturn(NeighbourhoodCursor.VALUES);
        Terms.Bucket blue = Mockito.mock(Terms.Bucket.class);
        Mockito.when(blue.getKey()).thenReturn("BLUE");
        Mockito.when(blue.getDocCount()).thenReturn(3L);
        Terms.Bucket red = Mockito.mock(Terms.Bucket.class);
        Mockito.when(red.getKey()).thenReturn("RED");
        Mockito.when(red.getDocCount()).thenReturn(1L);
        Mockito.doReturn(Arrays.asList(blue, red)).when(values).getBuckets();
        Recorder search = new Recorder(response(4, new Aggregations(Collections.<Aggregation>singletonList(values))));

        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2", "d3", "d4")),
                request().withAggregate(new Aggregate("name", 5)), 100, null, search).getNextResults(10);
        JsonNode aggs = search.sources.get(0).get("aggregations");
        assertEquals("name.keyword", aggs.get("values").get("terms").get("field").asText());
        assertEquals(5, aggs.get("values").get("terms").get("size").asInt());
        assertFalse("no stats for a text field", aggs.has("stats"));
        assertEquals(Arrays.asList("d1", "d2", "d3", "d4"), boolFilterIds(search.sources.get(0)));
        assertEquals("name", page.getAggregation().getField());
        assertEquals("BLUE", page.getAggregation().getValues().get(0).getValue());
        assertEquals(3, page.getAggregation().getValues().get(0).getCount());
        assertEquals(2, page.getAggregation().getValues().size());
        assertNull(page.getAggregation().getStats());
        assertEquals(4, page.getTotal());
    }

    @Test
    public void testAggregationOfANumberAddsItsStats() {
        Stats stats = Mockito.mock(Stats.class);
        Mockito.when(stats.getName()).thenReturn(NeighbourhoodCursor.STATS);
        Mockito.when(stats.getCount()).thenReturn(2L);
        Mockito.when(stats.getMin()).thenReturn(10.0);
        Mockito.when(stats.getMax()).thenReturn(30.0);
        Mockito.when(stats.getAvg()).thenReturn(20.0);
        Mockito.when(stats.getSum()).thenReturn(40.0);
        Recorder search = new Recorder(response(2, new Aggregations(Collections.<Aggregation>singletonList(stats))));

        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2")),
                request().withAggregate(new Aggregate("power", null)), 100, null, search).getNextResults(10);
        JsonNode aggs = search.sources.get(0).get("aggregations");
        assertEquals("power", aggs.get("values").get("terms").get("field").asText());
        assertEquals(NeighbourhoodCursor.DEFAULT_AGGREGATE_SIZE, aggs.get("values").get("terms").get("size").asInt());
        assertEquals("power", aggs.get("stats").get("stats").get("field").asText());
        NeighbourhoodQueryResult.Stats read = page.getAggregation().getStats();
        assertEquals(2, read.getCount());
        assertEquals(20.0, read.getAvg(), 0.0);
        assertEquals(40.0, read.getSum(), 0.0);
    }

    @Test
    public void testAggregationWithTextFacetsTheTextMatchesInsideTheNeighbourhood() {
        Recorder search = new Recorder(response(0, null));
        cursor(new PagesCursor(rows("d1")), request().withText(new Text("name", "x")).withAggregate(new Aggregate("color", 3)),
                100, null, search).getNextResults(10);
        JsonNode source = search.sources.get(0);
        assertEquals(Collections.singletonList("d1"), boolFilterIds(source));
        assertTrue(source.get("query").get("bool").has("must"));
        assertEquals("color", source.get("aggregations").get("values").get("terms").get("field").asText());
    }

    @Test
    public void testWithoutTextOrKnnTheHitsAreTheNeighbourhoodUnscored() {
        Recorder search = new Recorder(response(2, null, hit("d1", 0f, "{}"), hit("d2", 0f, "{}")));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1", "d2")), request(), 100, null, search).getNextResults(10);
        JsonNode bool = search.sources.get(0).get("query").get("bool");
        assertFalse("nothing but the filter", bool.has("must"));
        assertEquals(2, page.getTotal());
        assertNull(page.getHits().get(0).getScore());
    }

    @Test
    public void testPageSizeIsCappedAtTheResultWindow() {
        Recorder search = new Recorder(response(0, null));
        cursor(new PagesCursor(rows("d1")), request(), 100, null, search).getNextResults(1_000_000);
        assertEquals(NeighbourhoodCursor.MAX_HITS, search.sources.get(0).get("size").asInt());
    }

    @Test
    public void testTheWholeAnswerIsTheFirstPage() {
        Recorder search = new Recorder(response(1, null, hit("d1", 1f, "{}")));
        NeighbourhoodCursor cursor = cursor(new PagesCursor(rows("d1")), request().withText(new Text("name", "a")), 100, null, search);
        cursor.getNextResults(10);
        NeighbourhoodQueryResult second = cursor.getNextResults(10);
        assertTrue(second.getHits().isEmpty());
        assertEquals(0, second.getSize());
        assertEquals(1, second.getReached());
        assertEquals("one search for the cursor", 1, search.sources.size());
    }

    // ------------------------------------------------------------------ budgets

    @Test
    public void testATraversalBudgetStillFails() {
        PagesCursor rows = new PagesCursor(rows("d1"));
        rows.failure = new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "B"));
        Recorder search = new Recorder(null);
        try {
            cursor(rows, request(), 100, TraversalBudget.OnBreach.fail, search).getNextResults(10);
            fail("the traversal's budget breach reaches the caller");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
        assertTrue(search.sources.isEmpty());
    }

    @Test
    public void testATruncatedTraversalSearchesWhatItReached() {
        // a traversal cut short (onBreach truncate) returns a short page: the search runs on what was found
        Recorder search = new Recorder(response(0, null));
        NeighbourhoodQueryResult page = cursor(new PagesCursor(rows("d1")), request(), 100,
                TraversalBudget.OnBreach.truncate, search).getNextResults(10);
        assertEquals(Collections.singletonList("d1"), boolFilterIds(search.sources.get(0)));
        assertNull("the page driver flags the traversal's own breach", page.getTruncated());
    }

    // ------------------------------------------------------------------ the request checked: a clear 400

    private static void assertRefused(CreateNeighbourhoodCursorRequest request, AsgQuery query, String expected) {
        try {
            NeighbourhoodCursor.Target.resolve(request, query, null, schema());
            fail("refused: " + expected);
        } catch (FuseError.FuseErrorException e) {
            assertTrue("a refusal (400)", e.getError() instanceof FuseError.Refusal);
            assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(expected));
        }
    }

    @Test
    public void testMissingTagIsRefused() {
        assertRefused(new CreateNeighbourhoodCursorRequest(), ownsDragon(), "tag is required");
    }

    @Test
    public void testUnknownTagIsRefused() {
        assertRefused(new CreateNeighbourhoodCursorRequest().withTag("X"), ownsDragon(), "'X' is not a variable");
    }

    @Test
    public void testRelationshipTagIsRefused() {
        assertRefused(new CreateNeighbourhoodCursorRequest().withTag("B"), ownsDragon(), "must be a node with one type");
    }

    @Test
    public void testUntypedNodeTagIsRefused() {
        AsgQuery query = start("q", "Dragons").next(typed(1, "Person", "A")).next(rel(2, "own", Rel.Direction.R))
                .next(unTyped(3, "C")).build();
        assertRefused(request(), query, "must be a node with one type");
    }

    @Test
    public void testTagTheQueryDoesNotReturnIsRefused() {
        AsgQuery query = ownsDragon();
        Map<String, List<String>> returned = new LinkedHashMap<>();
        returned.put("A", Collections.emptyList());
        query.setReturnSpec(returned);
        assertRefused(request(), query, "must be returned by the query");
    }

    @Test
    public void testTextWithKnnIsRefused() {
        assertRefused(request().withText(new Text("name", "a")).withKnn(new Knn("embedding", Arrays.asList(1f), 1)),
                ownsDragon(), "text and knn can't be combined");
    }

    @Test
    public void testKnnWithAggregateIsRefused() {
        assertRefused(request().withKnn(new Knn("embedding", Arrays.asList(1f), 1)).withAggregate(new Aggregate("color", 1)),
                ownsDragon(), "aggregate can't be combined with knn");
    }

    @Test
    public void testUnknownPropertyIsRefused() {
        assertRefused(request().withText(new Text("height", "a")), ownsDragon(), "type 'Dragon' has no property 'height'");
        assertRefused(request().withAggregate(new Aggregate("height", 1)), ownsDragon(), "aggregate.field");
        assertRefused(request().withKnn(new Knn("height", Arrays.asList(1f), 1)), ownsDragon(), "knn.field");
    }

    @Test
    public void testBlankTextIsRefused() {
        assertRefused(request().withText(new Text("name", " ")), ownsDragon(), "text.query is required");
    }

    @Test
    public void testKnnWithoutVectorOrWithKOutOfRangeIsRefused() {
        assertRefused(request().withKnn(new Knn("embedding", Collections.emptyList(), 1)), ownsDragon(), "knn.vector is required");
        assertRefused(request().withKnn(new Knn("embedding", Arrays.asList(1f), 0)), ownsDragon(), "knn.k must be between 1 and");
        assertRefused(request().withKnn(new Knn("embedding", Arrays.asList(1f), NeighbourhoodCursor.MAX_HITS + 1)),
                ownsDragon(), "knn.k must be between 1 and");
        assertRefused(request().withKnn(new Knn(null, Arrays.asList(1f), 1)), ownsDragon(), "knn.field is required");
    }

    @Test
    public void testAggregateSizeOutOfRangeIsRefused() {
        assertRefused(request().withAggregate(new Aggregate("color", 0)), ownsDragon(), "aggregate.size must be between 1 and");
        assertRefused(request().withAggregate(new Aggregate("color", NeighbourhoodCursor.MAX_AGGREGATE_SIZE + 1)),
                ownsDragon(), "aggregate.size must be between 1 and");
        assertRefused(request().withAggregate(new Aggregate(null, 1)), ownsDragon(), "aggregate.field is required");
    }

    @Test
    public void testTypeWithoutAnIndexIsRefused() {
        AsgQuery query = start("q", "Dragons").next(typed(1, "Horse", "H")).build();
        assertRefused(new CreateNeighbourhoodCursorRequest().withTag("H"), query, "has no index of its own");
    }

    @Test
    public void testValidRequestResolvesTheTypeAndItsIndices() {
        NeighbourhoodCursor.Target target = target(request().withText(new Text("name", "a")));
        assertEquals("Dragon", target.getType());
        assertEquals(Collections.singletonList("dragon"), target.getIndices());
        // a query that returns the tag (RETURN C) is accepted
        AsgQuery query = ownsDragon();
        Map<String, List<String>> returned = new HashMap<>();
        returned.put("C", Collections.emptyList());
        query.setReturnSpec(returned);
        assertEquals("C", NeighbourhoodCursor.Target.resolve(request(), query, null, schema()).getTag());
    }

    // ------------------------------------------------------------------ the cap on the filter

    @Test
    public void testRequestMaxIdsLowersTheCapButNeverRaisesIt() {
        assertEquals(10_000, NeighbourhoodCursor.maxIds(10_000, null));
        assertEquals(50, NeighbourhoodCursor.maxIds(10_000, 50L));
        assertEquals(10_000, NeighbourhoodCursor.maxIds(10_000, 1_000_000L));
    }

    @Test
    public void testNonPositiveMaxIdsIsRefused() {
        try {
            NeighbourhoodCursor.maxIds(10_000, 0L);
            fail("refused");
        } catch (FuseError.FuseErrorException e) {
            assertTrue(e.getError() instanceof FuseError.Refusal);
            assertTrue(e.getError().getErrorDescription().contains("maxIds must be a positive number"));
        }
    }

    @Test
    public void testEngineCapDefaultsAndIsHeldUnderTheCeiling() {
        assertEquals(NeighbourhoodCursor.DEFAULT_MAX_IDS, NeighbourhoodCursor.Factory.maxIdsCap(ConfigFactory.empty()));
        assertEquals(500, NeighbourhoodCursor.Factory.maxIdsCap(
                ConfigFactory.parseString(NeighbourhoodCursor.MAX_IDS_CONFIG + " = 500")));
        assertEquals(NeighbourhoodCursor.MAX_IDS_CEILING, NeighbourhoodCursor.Factory.maxIdsCap(
                ConfigFactory.parseString(NeighbourhoodCursor.MAX_IDS_CONFIG + " = 1000000")));
        assertEquals(NeighbourhoodCursor.DEFAULT_MAX_IDS, NeighbourhoodCursor.Factory.maxIdsCap(
                ConfigFactory.parseString(NeighbourhoodCursor.MAX_IDS_CONFIG + " = 0")));
    }

    /** ROADMAP F51.1 (R11): the search of a Filter entity's neighbourhood keeps its query beside the ids */
    @Test
    public void testFilterEntityTargetAndsItsQueryWithTheIds() {
        AsgQuery query = start("q", "Dragons")
                .next(typed(1, "Person", "A"))
                .next(rel(2, "own", Rel.Direction.R, "B"))
                .next(typed(3, "BlackDragon", "C"))
                .build();
        org.opensearch.index.query.QueryBuilder black = org.opensearch.index.query.QueryBuilders.termQuery("color", "BLACK");
        GraphVertexSchema blackDragon = new com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema("BlackDragon", "Dragon",
                black, new com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint.Impl(
                org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__.has(org.apache.tinkerpop.gremlin.structure.T.label, "Dragon")),
                java.util.Optional.empty(), java.util.Optional.of(new StaticIndexPartitions("dragon")),
                Collections.singletonList(new GraphElementPropertySchema.Impl("color", "string")), java.util.Optional.empty());
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(Collections.singletonList(blackDragon),
                Collections.emptyList());
        NeighbourhoodCursor.Target target = NeighbourhoodCursor.Target.resolve(request(), query, null, schema);
        assertEquals(Collections.singletonList("dragon"), target.indices);
        String source = NeighbourhoodCursor.source(request(), target, Arrays.asList("d1", "d2"), 10).toString();
        assertTrue(source, source.contains("\"color\""));
        assertTrue(source, source.contains("BLACK"));
        assertTrue(source, source.contains("d1"));

        // the base's neighbourhood: the ids alone, as before
        String base = NeighbourhoodCursor.source(request(), target(request()), Arrays.asList("d1"), 10).toString();
        assertFalse(base, base.contains("BLACK"));
    }
}
