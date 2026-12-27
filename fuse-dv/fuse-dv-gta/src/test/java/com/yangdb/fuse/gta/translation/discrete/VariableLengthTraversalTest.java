package com.yangdb.fuse.gta.translation.discrete;

import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.cursor.discrete.CountTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.ForwardOnlyPathsTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.PathsTraversalCursor;
import com.yangdb.fuse.executor.opensearch.ProfilingClient;
import com.yangdb.fuse.gta.strategy.discrete.M1PlanOpTranslationStrategy;
import com.yangdb.fuse.gta.translation.ChainedPlanOpTraversalTranslator;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.profile.QueryProfile;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentCount;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.unipop.process.traversal.strategy.FuseStandardStrategyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.transport.client.Client;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.OntologyTestUtils.KNOW;
import static com.yangdb.fuse.model.OntologyTestUtils.PERSON;
import static com.yangdb.fuse.model.OntologyTestUtils.createDragonsOntologyShort;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.unipop.controller.discrete.FilterEntityLoaderLayoutTraversalTest.end;
import static com.yangdb.fuse.unipop.controller.discrete.FilterEntityLoaderLayoutTraversalTest.relationship;
import static com.yangdb.fuse.unipop.controller.discrete.FilterEntityLoaderLayoutTraversalTest.relationshipSchema;

/**
 * F2.2 PR 4, end to end below the REST layer: {@code (a:Person {firstName: 'p0'})-[:know*n..m]-(b:Person)} planned by
 * hand, translated by the shipped discrete translator (M1), run on the discrete controllers of an embedded node in the
 * loader layout (one document per direction), and read by the paths, forwardPaths and count cursors. The rows are
 * checked against an in-test enumerator of the edge-unique paths (Cypher: relationships unique, nodes may repeat).
 */
public class VariableLengthTraversalTest {
    private static final String PEOPLE = "f22_people", KNOWS = "f22_knows";
    /** id, from, to: a 2-cycle (k01, k10), a triangle (k01, k12, k20) and a tail (k23, k34) */
    private static final String[][] RELATIONSHIPS = {
            {"k01", "p0", "p1"}, {"k10", "p1", "p0"}, {"k12", "p1", "p2"}, {"k20", "p2", "p0"}, {"k23", "p2", "p3"}, {"k34", "p3", "p4"}};
    private static final Ontology.Accessor ONT = new Ontology.Accessor(createDragonsOntologyShort());
    private static ProfilingClient client;
    private static UniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance("knowledge");
        Client node = ElasticEmbeddedNode.getClient("knowledge", ElasticEmbeddedNode.TRANSPORT_PORT);
        for (String index : Arrays.asList(PEOPLE, KNOWS)) {
            if (node.admin().indices().prepareExists(index).get().isExists()) {
                node.admin().indices().prepareDelete(index).get();
            }
        }
        node.admin().indices().prepareCreate(PEOPLE).setMapping("type", "type=keyword", "firstName", "type=keyword").get();
        node.admin().indices().prepareCreate(KNOWS).setMapping("type", "type=keyword", "direction", "type=keyword",
                "entityA.id", "type=keyword", "entityA.type", "type=keyword",
                "entityB.id", "type=keyword", "entityB.type", "type=keyword").get();
        BulkRequestBuilder bulk = node.prepareBulk();
        for (int i = 0; i < 5; i++) {
            bulk.add(node.prepareIndex(PEOPLE).setId("p" + i).setSource("type", PERSON.type, "firstName", "p" + i));
        }
        for (String[] r : RELATIONSHIPS) {
            bulk.add(node.prepareIndex(KNOWS).setId(r[0] + ".out").setSource(relationship(KNOW.getName(), "out", r[1], PERSON.type, r[2], PERSON.type)));
            bulk.add(node.prepareIndex(KNOWS).setId(r[0] + ".in").setSource(relationship(KNOW.getName(), "in", r[2], PERSON.type, r[1], PERSON.type)));
        }
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        node.admin().indices().prepareRefresh(PEOPLE, KNOWS).get();

        client = new ProfilingClient(node);
        StaticIndexPartitions knows = new StaticIndexPartitions(KNOWS);
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(new GraphVertexSchema.Impl(PERSON.type, new StaticIndexPartitions(PEOPLE),
                        Collections.singletonList(new GraphElementPropertySchema.Impl("firstName", "string")))),
                Arrays.asList(
                        relationshipSchema(KNOW.getName(), end("entityA.id", PERSON.type, null), end("entityB.id", PERSON.type, null), Direction.OUT, knows),
                        relationshipSchema(KNOW.getName(), end("entityA.id", PERSON.type, null), end("entityB.id", PERSON.type, null), Direction.IN, knows)));
        graph = com.yangdb.fuse.unipop.controller.discrete.FilterEntityLoaderLayoutTraversalTest.graph(client, schema, new FuseStandardStrategyProvider());
    }

    // the query

    private static AsgQuery query(Rel.Direction dir) {
        return query(dir, null);
    }

    /** the query with a filter on B's firstName too, when bName is given: the paths from p0 that end at bName */
    private static AsgQuery query(Rel.Direction dir, String bName) {
        return AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(ePropGroup(101, EProp.of(101, "firstName", Constraint.of(eq, "p0"))))
                .next(rel(2, KNOW.getrType(), dir, "r").below(relProp(201)))
                .next(typed(3, PERSON.type, "B"))
                .next(quant1(4, QuantType.all))
                .in(bName == null ? ePropGroup(301) : ePropGroup(301, EProp.of(301, "firstName", Constraint.of(eq, bName))))
                .build();
    }

    private static <T extends EBase> AsgEBase<T> at(AsgQuery query, int eNum) {
        return AsgQueryUtil.element$(query, eNum);
    }

    private static PlanWithCost<Plan, PlanDetailedCost> plan(AsgQuery query, int n, int m) {
        return new PlanWithCost<>(new Plan(new EntityOp(at(query, 1)), new EntityFilterOp(at(query, 101)),
                new RelationRangeOp(at(query, 2), n, m), new RelationFilterOp(at(query, 201)),
                new EntityOp(at(query, 3)), new EntityFilterOp(at(query, 301))),
                new PlanDetailedCost(new DoubleCost(1.0), Collections.emptyList()));
    }

    @SuppressWarnings("unchecked")
    private static Traversal<?, Path> traversal(PlanWithCost<Plan, PlanDetailedCost> plan) {
        GraphTraversal<?, ?> translated = new ChainedPlanOpTraversalTranslator(new M1PlanOpTranslationStrategy())
                .translate(plan, new TranslationContext(ONT, graph.traversal()));
        return translated.path();
    }

    private static TraversalCursorContext context(AsgQuery query, PlanWithCost<Plan, PlanDetailedCost> plan, CreateCursorRequest request) {
        QueryResource resource = Mockito.mock(QueryResource.class);
        Mockito.when(resource.getQueryMetadata()).thenReturn(
                new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile, "q", "q", false, 0, 0));
        Mockito.when(resource.getExecutionPlan()).thenReturn(plan);
        Mockito.when(resource.getAsgQuery()).thenReturn(query);
        return new TraversalCursorContext(null, null, null, ONT.get(), resource, request, "1", null, traversal(plan));
    }

    private static List<Assignment> rows(Rel.Direction dir, int n, int m) {
        return rows(query(dir), n, m);
    }

    private static List<Assignment> rows(AsgQuery query, int n, int m) {
        return new PathsTraversalCursor(context(query, plan(query, n, m), new CreatePathsCursorRequest())).getNextResults(1000).getAssignments();
    }

    // the oracle

    /** every walk from p0 of n..m relationships that uses no relationship twice, as its relationship ids */
    private static Set<List<String>> enumerate(boolean undirected, int n, int m) {
        Set<List<String>> paths = new HashSet<>();
        walk("p0", new ArrayList<>(), undirected, n, m, paths);
        return paths;
    }

    private static void walk(String at, List<String> used, boolean undirected, int n, int m, Set<List<String>> paths) {
        if (used.size() >= n) {
            paths.add(new ArrayList<>(used));
        }
        if (used.size() == m) {
            return;
        }
        for (String[] r : RELATIONSHIPS) {
            String next = r[1].equals(at) ? r[2] : undirected && r[2].equals(at) ? r[1] : null;
            if (next != null && !used.contains(r[0])) {
                used.add(r[0]);
                walk(next, used, undirected, n, m, paths);
                used.remove(used.size() - 1);
            }
        }
    }

    /** a row's relationships in level order, as stored ids ({@code know:k01} -> {@code k01}) */
    private static List<String> relationships(Assignment row) {
        List<Relationship> rels = new ArrayList<>((List<Relationship>) row.getRelationships());
        rels.sort(Comparator.comparingInt(r -> Integer.parseInt(r.getrTag().substring("r_r".length()))));
        return rels.stream().map(r -> r.getrID().substring(r.getrID().indexOf(':') + 1)).collect(Collectors.toList());
    }

    private static Set<List<String>> paths(List<Assignment> rows) {
        Set<List<String>> paths = rows.stream().map(VariableLengthTraversalTest::relationships).collect(Collectors.toSet());
        Assert.assertEquals("one row per path", rows.size(), paths.size());
        return paths;
    }

    /** the plan the planner picks when it starts at B: B first, the relationship reversed, A's filter at the end */
    private static List<Assignment> rowsFromTheFarEnd(Rel.Direction dir, int n, int m) {
        return rowsFromTheFarEnd(query(dir), dir, n, m);
    }

    private static List<Assignment> rowsFromTheFarEnd(AsgQuery query, Rel.Direction dir, int n, int m) {
        Rel rel = (Rel) at(query, 2).geteBase();
        Rel reversed = new Rel(rel.geteNum(), rel.getrType(), dir == Rel.Direction.R ? Rel.Direction.L
                : dir == Rel.Direction.L ? Rel.Direction.R : dir, rel.getWrapper(), rel.getNext(), rel.getB());
        reversed.seteTag(rel.geteTag());
        AsgEBase<Rel> reversedRel = AsgEBase.Builder.<Rel>get().withEBase(reversed).build();
        PlanWithCost<Plan, PlanDetailedCost> plan = new PlanWithCost<>(new Plan(new EntityOp(at(query, 3)), new EntityFilterOp(at(query, 301)),
                new RelationRangeOp(reversedRel, n, m), new RelationFilterOp(at(query, 201)),
                new EntityOp(at(query, 1)), new EntityFilterOp(at(query, 101))),
                new PlanDetailedCost(new DoubleCost(1.0), Collections.emptyList()));
        return new PathsTraversalCursor(context(query, plan, new CreatePathsCursorRequest())).getNextResults(1000).getAssignments();
    }

    /** the directed paths of enumerate(false, n, m) whose last relationship ends at node */
    private static Set<List<String>> endingAt(String node, int n, int m) {
        Map<String, String> to = new HashMap<>();
        for (String[] r : RELATIONSHIPS) {
            to.put(r[0], r[2]);
        }
        return enumerate(false, n, m).stream().filter(p -> node.equals(to.get(p.get(p.size() - 1)))).collect(Collectors.toSet());
    }

    // the tests

    @Test
    public void testUndirectedRowsAreTheEdgeUniquePathsOfOneToThreeHops() {
        Set<List<String>> expected = enumerate(true, 1, 3);
        Assert.assertEquals(expected, paths(rows(Rel.Direction.RL, 1, 3)));
    }

    @Test
    public void testDirectedRowsKeepTheDirectionAndLetANodeRepeat() {
        Set<List<String>> got = paths(rows(Rel.Direction.R, 1, 2));
        Assert.assertEquals(enumerate(false, 1, 2), got);
        // p0 -k01-> p1 -k10-> p0: the start again, over two different relationships
        Assert.assertTrue(got.toString(), got.contains(Arrays.asList("k01", "k10")));
    }

    @Test
    public void testUndirectedTwoCycleNeverWalksBackOverTheSameRelationship() {
        Set<List<String>> got = paths(rows(Rel.Direction.RL, 2, 2));
        Assert.assertEquals(enumerate(true, 2, 2), got);
        Assert.assertTrue(got.toString(), got.contains(Arrays.asList("k01", "k10")));
        for (List<String> path : got) {
            Assert.assertEquals("a relationship used twice: " + path, path.size(), new HashSet<>(path).size());
        }
    }

    @Test
    public void testRowsTagTheLevelsByPosition() {
        for (Assignment row : rows(Rel.Direction.RL, 1, 3)) {
            List<Relationship> rels = (List<Relationship>) row.getRelationships();
            int k = rels.size();
            // an entity met twice in a row (A = B = p0) is one entity with both tags
            Map<String, Entity> entities = new HashMap<>();
            ((List<Entity>) row.getEntities()).forEach(e -> e.geteTag().forEach(tag -> entities.put(tag, e)));
            Set<String> tags = new HashSet<>(Arrays.asList("A", "B"));
            for (int i = 1; i < k; i++) {
                tags.add(RelationRangeOp.nodeTag("r", i));
            }
            Assert.assertEquals(row.toString(), tags, entities.keySet());
            Assert.assertEquals("p0", entities.get("A").geteID());
            Assert.assertEquals(PERSON.type, entities.get("B").geteType());
            Set<String> relTags = rels.stream().map(Relationship::getrTag).collect(Collectors.toSet());
            for (int i = 1; i <= k; i++) {
                Assert.assertTrue(row.toString(), relTags.contains(RelationRangeOp.relationshipTag("r", i)));
            }
            // the chain of tags: level i goes from the node before it to the node after it
            for (Relationship r : rels) {
                int i = Integer.parseInt(r.getrTag().substring("r_r".length()));
                String from = i == 1 ? "A" : RelationRangeOp.nodeTag("r", i - 1);
                String to = i == k ? "B" : RelationRangeOp.nodeTag("r", i);
                Set<String> ends = new HashSet<>(Arrays.asList(r.geteTag1(), r.geteTag2()));
                Assert.assertEquals(row.toString(), new HashSet<>(Arrays.asList(from, to)), ends);
                Set<String> ids = new HashSet<>(Arrays.asList(r.geteID1(), r.geteID2()));
                Assert.assertEquals(row.toString(), new HashSet<>(Arrays.asList(entities.get(from).geteID(), entities.get(to).geteID())), ids);
            }
        }
    }

    @Test
    public void testForwardPathsCursorGivesTheSameRows() {
        AsgQuery query = query(Rel.Direction.RL);
        List<Assignment> forward = new ForwardOnlyPathsTraversalCursor(context(query, plan(query, 1, 3), new CreatePathsCursorRequest()))
                .getNextResults(1000).getAssignments();
        Assert.assertEquals(paths(rows(Rel.Direction.RL, 1, 3)), paths(forward));
    }

    @Test
    public void testCountCursorCountsPaths() {
        AsgQuery query = query(Rel.Direction.RL);
        AssignmentCount count = (AssignmentCount) new CountTraversalCursor(context(query, plan(query, 1, 3), new CreatePathsCursorRequest()))
                .getNextResults(1000).getAssignments().get(0);
        long paths = enumerate(true, 1, 3).size();
        Assert.assertEquals(count.toString(), paths, count.getLabelsCount().get(KNOW.getName()).get());
        Assert.assertEquals(count.toString(), 2 * paths, count.getLabelsCount().get(PERSON.type).get());
    }

    @Test
    public void testProfileShowsOneSearchPerLevel() {
        AsgQuery query = query(Rel.Direction.RL);
        PlanWithCost<Plan, PlanDetailedCost> plan = plan(query, 1, 3);
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        try {
            scope.attach("q", "c", "p", plan);
            Assert.assertEquals(enumerate(true, 1, 3).size(), traversal(plan).toList().size());
            QueryProfile.Step hop = scope.toProfile().getSteps().stream()
                    .filter(step -> step.getAsg() != null && "r".equals(step.getAsg().getTag()))
                    .findFirst().orElseThrow(() -> new AssertionError("no profile step for the range op"));
            Assert.assertEquals("one search per level, the frontier in one bulk", Integer.valueOf(3), hop.getRequests().get("search"));
        } finally {
            scope.close();
        }
    }

    @Test
    public void testBudgetFailNamesTheBudgetAndTheHop() {
        AsgQuery query = query(Rel.Direction.RL);
        // the start (1) and level 1 (3 relationships of p0) pass; level 2 reads 6 more
        try {
            new BudgetScope(new TraversalBudget(5L, null, null, null, null)).run(() -> traversal(plan(query, 1, 3)).toList());
            Assert.fail("expected the budget to be exceeded");
        } catch (BudgetExceededException e) {
            BudgetBreach breach = e.getBreach();
            Assert.assertEquals(TraversalBudget.MAX_NODES, breach.getBudget());
            Assert.assertEquals("A<-->B", breach.getHop());
        }
    }

    /** the most partial paths one level holds: the edge-unique paths of 1, 2, ... m relationships, the largest set */
    private static long widestLevel(int m) {
        long widest = 0;
        for (int k = 1; k <= m; k++) {
            widest = Math.max(widest, enumerate(true, k, k).size());
        }
        return widest;
    }

    @Test
    public void testMaxPathsCountsEachLevelOnItsOwn() {
        AsgQuery query = query(Rel.Direction.RL);
        long widest = widestLevel(3), all = enumerate(true, 1, 3).size();
        Assert.assertTrue("the levels together pass the widest one", all > widest);
        BudgetScope scope = new BudgetScope(new TraversalBudget().withMaxPaths(widest));
        Assert.assertEquals(all, scope.run(() -> traversal(plan(query, 1, 3)).toList()).size());
        Assert.assertNull(scope.getBreach());
    }

    @Test
    public void testMaxPathsFailNamesTheBudgetAndTheHop() {
        AsgQuery query = query(Rel.Direction.RL);
        long limit = widestLevel(3) - 1;
        try {
            new BudgetScope(new TraversalBudget().withMaxPaths(limit)).run(() -> traversal(plan(query, 1, 3)).toList());
            Assert.fail("expected maxPaths to be exceeded");
        } catch (BudgetExceededException e) {
            Assert.assertEquals(TraversalBudget.MAX_PATHS, e.getBreach().getBudget());
            Assert.assertEquals(limit, e.getBreach().getLimit());
            Assert.assertEquals("A<-->B", e.getBreach().getHop());
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("maxPaths=" + limit));
        }
    }

    @Test
    public void testMaxPathsTruncateKeepsThePathsFoundSoFar() {
        AsgQuery query = query(Rel.Direction.RL);
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, TraversalBudget.OnBreach.truncate)
                .withMaxPaths(widestLevel(3) - 1));
        List<Assignment> rows = scope.run(() -> new PathsTraversalCursor(context(query, plan(query, 1, 3), new CreatePathsCursorRequest()))
                .getNextResults(1000).getAssignments());
        Assert.assertEquals(TraversalBudget.MAX_PATHS, scope.getBreach().getBudget());
        Set<List<String>> all = enumerate(true, 1, 3), got = paths(rows);
        Assert.assertFalse("some paths are found", got.isEmpty());
        Assert.assertTrue(got.size() + " of " + all.size(), got.size() < all.size());
        Assert.assertTrue("every row is a real path", all.containsAll(got));
    }

    /** pages of {@code size} rows from one cursor, each page run under the cursor's one budget (as the page driver does) */
    private static List<List<Assignment>> pages(BudgetScope scope, int size) {
        AsgQuery query = query(Rel.Direction.RL);
        PathsTraversalCursor cursor = new PathsTraversalCursor(context(query, plan(query, 1, 3), new CreatePathsCursorRequest()));
        List<List<Assignment>> pages = new ArrayList<>();
        for (List<Assignment> page = scope.run(() -> cursor.getNextResults(size).getAssignments()); !page.isEmpty();
             page = scope.run(() -> cursor.getNextResults(size).getAssignments())) {
            pages.add(page);
        }
        return pages;
    }

    @Test
    public void testPagingUnderMaxPathsGivesEveryPathOnceAcrossPages() {
        // the per-level counts add up over the pages of one cursor: a limit the whole answer stays within is not
        // passed by reading it in small pages
        BudgetScope scope = new BudgetScope(new TraversalBudget().withMaxPaths(widestLevel(3)));
        List<List<Assignment>> pages = pages(scope, 3);
        List<Assignment> rows = pages.stream().flatMap(List::stream).collect(Collectors.toList());
        Assert.assertTrue(pages.size() + " pages", pages.size() > 2);
        Assert.assertEquals(enumerate(true, 1, 3), paths(rows)); // paths() also checks no row repeats
        Assert.assertNull(scope.getBreach());
    }

    @Test
    public void testPagingPastMaxPathsFailsOnTheFirstPage() {
        // a page of one row already reads its level in bulk (the repeat's levels are read a bulk at a time), so a
        // limit the widest level passes is refused before any row is answered, not on a later page
        BudgetScope scope = new BudgetScope(new TraversalBudget().withMaxPaths(widestLevel(3) - 1));
        AsgQuery query = query(Rel.Direction.RL);
        PathsTraversalCursor cursor = new PathsTraversalCursor(context(query, plan(query, 1, 3), new CreatePathsCursorRequest()));
        try {
            scope.run(() -> cursor.getNextResults(1));
            Assert.fail("expected maxPaths to be exceeded on the first page");
        } catch (BudgetExceededException e) {
            Assert.assertEquals(TraversalBudget.MAX_PATHS, e.getBreach().getBudget());
        }
    }

    @Test
    public void testPagingPastMaxPathsTruncatesAndAnswersEachPathOnce() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, TraversalBudget.OnBreach.truncate)
                .withMaxPaths(widestLevel(3) - 1));
        List<Assignment> rows = pages(scope, 2).stream().flatMap(List::stream).collect(Collectors.toList());
        Assert.assertEquals(TraversalBudget.MAX_PATHS, scope.getBreach().getBudget());
        Set<List<String>> all = enumerate(true, 1, 3), got = paths(rows);
        Assert.assertTrue(got.size() + " of " + all.size(), !got.isEmpty() && got.size() < all.size());
        Assert.assertTrue("every row is a real path, once", all.containsAll(got));
    }

    @Test
    public void testBudgetTruncateStopsAndRemembersWhy() {
        AsgQuery query = query(Rel.Direction.RL);
        BudgetScope scope = new BudgetScope(new TraversalBudget(5L, null, null, null, TraversalBudget.OnBreach.truncate));
        List<Path> paths = scope.run(() -> traversal(plan(query, 1, 3)).toList());
        Assert.assertNotNull("the truncated flag's source", scope.getBreach());
        Assert.assertEquals(TraversalBudget.MAX_NODES, scope.getBreach().getBudget());
        Assert.assertTrue(paths.size() + " paths", paths.size() < enumerate(true, 1, 3).size());
    }

    @Test
    public void testFarEndFilterKeepsOnlyThePathsBackToTheStart() {
        // S5's ring query (a {id})-[*n..m]->(b {id}) with a = b: the 2-cycle and the triangle, nothing that ends elsewhere
        Set<List<String>> expected = endingAt("p0", 1, 3);
        Assert.assertEquals(new HashSet<>(Arrays.asList(Arrays.asList("k01", "k10"), Arrays.asList("k01", "k12", "k20"))), expected);
        Assert.assertEquals(expected, paths(rows(query(Rel.Direction.R, "p0"), 1, 3)));
    }

    @Test
    public void testFarEndFilterOnAnotherNodeKeepsThePathsThatEndThere() {
        Set<List<String>> expected = endingAt("p3", 1, 4);
        Assert.assertFalse(expected.isEmpty());
        Assert.assertEquals(expected, paths(rows(query(Rel.Direction.R, "p3"), 1, 4)));
    }

    @Test
    public void testCyclePlannedFromTheFarEndFindsTheSameNumberOfPaths() {
        // with both ends filtered the planner may start at B; the rows list the levels from where the plan started
        List<Assignment> rows = rowsFromTheFarEnd(query(Rel.Direction.R, "p0"), Rel.Direction.R, 1, 3);
        Assert.assertEquals(rows.toString(), endingAt("p0", 1, 3).size(), rows.size());
    }

    @Test
    public void testPlanFromTheFarEndFindsTheSamePaths() {
        List<Assignment> rows = rowsFromTheFarEnd(Rel.Direction.R, 1, 2);
        Assert.assertEquals(rows.toString(), enumerate(false, 1, 2).size(), rows.size());
    }
}
