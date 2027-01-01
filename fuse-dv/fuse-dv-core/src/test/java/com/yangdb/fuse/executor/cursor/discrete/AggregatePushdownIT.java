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

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.discrete.M1ElasticUniGraphProvider;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.ProfilingClient;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgAggregation;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Order;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.budget.TraversalBudget.OnBreach;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.profile.QueryProfile;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.TableQueryResult;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphRedundantPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.test.BaseITMarker;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversalSource;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.admin.indices.delete.DeleteIndexRequest;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequestBuilder;
import org.opensearch.action.search.CreatePitAction;
import org.opensearch.action.search.CreatePitRequest;
import org.opensearch.action.search.DeletePitAction;
import org.opensearch.action.search.DeletePitRequest;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchType;
import org.opensearch.action.support.IndicesOptions;
import org.opensearch.action.support.WriteRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.metrics.Stats;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.dispatcher.driver.CursorDriverBase.CONTEXT;
import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.client;
import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static org.junit.Assert.*;

/**
 * F18: OpenSearch's groups against the fold's, on the same documents of a real node with three shards. Every case computes
 * both ways and compares the tables; {@code pushed} and {@code folded} also say which way the cursor took.
 */
public class AggregatePushdownIT implements BaseITMarker {
    private static final String INDEX = "count_pushdown_it";
    private static final Column COUNT = new Column("n", Function.count, false, null, null);
    private static final List<String[]> PROPERTIES = Arrays.asList(new String[]{"name", "string"}, new String[]{"color", "text"},
            new String[]{"power", "int"}, new String[]{"serial", "long"}, new String[]{"weight", "double"},
            new String[]{"height", "float"}, new String[]{"born", "date"}, new String[]{"gender", "Gender"},
            new String[]{"airport", "string"});
    private static final String FIELDS = "'type':{'type':'keyword'},'color':{'type':'text','fields':{'keyword':{'type':'keyword'}}},"
            + "'power':{'type':'integer'},'serial':{'type':'long'},'weight':{'type':'double'},'height':{'type':'float'},"
            + "'born':{'type':'date','format':'yyyy-MM-dd HH:mm:ss||yyyy-MM-dd||epoch_millis'},'gender':{'type':'integer'}";
    private static final String NAME = ",'name':{'type':'keyword'}";
    /** a relationship to an Airport, which has no documents: its id and city are fields of the node's document */
    private static final String AIRPORT = ",'num':{'type':'keyword'},'airport':{'type':'keyword'},'airportCity':{'type':'keyword'}";

    /** the engine's own client, over HTTP: its answers are parsed from JSON */
    private static Client rest;
    private CountingClient counting;
    private long maxGroups;
    private String label;
    private Traversal<?, ?> condition;
    /** the pattern is (d)-[:At]->(a:Airport), not the node alone; its plan starts at the node, or at the end */
    private boolean hop;
    private boolean fromTheEnd;
    /** Airports are derived from both types of node, not only the pattern's */
    private boolean everySource;
    private Traversal<?, ?> endCondition;
    /** where the relationship is read from */
    private String relationships = INDEX;
    /** the Airport has a property named type, from the document's airportCity */
    private boolean typeOfTheEnd;

    @BeforeClass
    public static void connect() {
        rest = ClientFactory.remote(new String[]{"localhost"}, ElasticEmbeddedNode.HTTP_PORT, Settings.EMPTY);
    }

    @AfterClass
    public static void disconnect() {
        rest.close();
    }

    @Before
    public void setUp() {
        counting = new CountingClient(rest);
        maxGroups = 1000;
        label = "Dragon";
        condition = null;
    }

    @After
    public void tearDown() {
        PointInTimes.releaseQuery("countQuery");
        client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
    }

    //region Both ways
    private static void index(String fields, String... documents) {
        client.admin().indices().prepareCreate(INDEX).setSettings(Settings.builder().put("number_of_shards", 3)
                .put("number_of_replicas", 0).build()).setMapping(("{'properties':{" + fields + "}}").replace('\'', '"')).get();
        add(0, documents);
    }

    private static void add(int firstId, String... documents) {
        if (documents.length == 0) {
            return;
        }
        BulkRequestBuilder bulk = client.prepareBulk().setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE);
        for (int i = 0; i < documents.length; i++) {
            bulk.add(document(String.valueOf(firstId + i), documents[i]));
        }
        BulkResponse response = bulk.get();
        assertFalse(response.buildFailureMessage(), response.hasFailures());
    }

    private static IndexRequestBuilder document(String id, String fields) {
        // an event has the field of its id, and no type
        String all = fields.startsWith("'num'") ? fields : "'type':'Dragon'" + (fields.isEmpty() ? "" : "," + fields);
        return client.prepareIndex(INDEX).setId(id).setSource(("{" + all + "}")
                .replace('\'', '"'), XContentType.JSON);
    }

    private static void openPointInTime() {
        String pit = client.execute(CreatePitAction.INSTANCE, new CreatePitRequest(TimeValue.timeValueMinutes(1), false, INDEX))
                .actionGet().getId();
        PointInTimes.register(PointInTimes.cursorContext("countQuery", "1"), new PointInTimes.Handle(pit, 60_000, answered -> { },
                () -> client.execute(DeletePitAction.INSTANCE, new DeletePitRequest(pit)).actionGet()));
    }

    private static Column key(String property) {
        return Column.key("d." + property, "d", property);
    }

    private static Column having(String property) {
        return new Column("having " + property, Function.count, false, "d", property);
    }

    /** {@code function(d.property)}, named as such */
    private static Column of(Function function, String property) {
        return new Column(function + "(d." + property + ")", function, false, "d", property);
    }

    /** the sum, avg, min and max of a property */
    private static Column[] all(String property, Column... before) {
        List<Column> columns = new ArrayList<>(Arrays.asList(before));
        for (Function function : Arrays.asList(Function.sum, Function.avg, Function.min, Function.max)) {
            columns.add(of(function, property));
        }
        return columns.toArray(new Column[0]);
    }

    private static AsgAggregation columns(Column... columns) {
        return new AsgAggregation(Arrays.asList(columns), Collections.emptyList(), 0, null);
    }

    private static Ontology ontology() {
        List<Property> properties = new ArrayList<>(Arrays.asList(new Property("id", "id", "string"), new Property("type", "type", "string")));
        PROPERTIES.forEach(p -> properties.add(new Property(p[0], p[0], p[1])));
        List<EntityType> types = new ArrayList<>();
        properties.add(new Property("city", "city", "string"));
        for (String type : Arrays.asList("Dragon", "Strong", "Flight", "Airport")) {
            EntityType entity = new EntityType();
            entity.seteType(type);
            entity.setName(type);
            PROPERTIES.forEach(p -> entity.getProperties().add(p[0]));
            entity.getProperties().add("city");
            types.add(entity);
        }
        RelationshipType at = new RelationshipType("At", "At", true);
        for (String type : Arrays.asList("Dragon", "Flight")) {
            at.addPair(new EPair(type, "Airport"));
        }
        return Ontology.OntologyBuilder.anOntology().withOnt("o").withEntityTypes(types).withRelationshipTypes(Collections.singletonList(at))
                .withProperties(new HashSet<>(properties)).build();
    }

    private GraphElementSchemaProvider schema() {
        List<GraphElementPropertySchema> properties = new ArrayList<>();
        PROPERTIES.forEach(p -> properties.add(new GraphElementPropertySchema.Impl(p[0], p[1])));
        StaticIndexPartitions index = new StaticIndexPartitions(INDEX);
        List<GraphVertexSchema> nodes = new ArrayList<>(Arrays.asList(
                new GraphVertexSchema.Impl("Dragon", index, properties),
                // a Filter entity (F51.1): the dragons with a power of 50 or more
                new FilterVertexSchema("Strong", "Dragon", QueryBuilders.rangeQuery("power").gte(50),
                        new GraphElementConstraint.Impl(__.start().and(__.start().has(T.label, "Dragon"), __.start().has("power", P.gte(50)))),
                        Optional.empty(), Optional.of(index), properties, Optional.empty())));
        if (!hop) {
            return new GraphElementSchemaProvider.Impl(nodes, Collections.emptyList());
        }
        // an event index's entity (F21): its id is a field, which two documents may share
        nodes.add(new GraphVertexSchema.Impl("Flight", new GraphElementConstraint.Impl(__.start().has("num", new ExistsP<>())), Optional.empty(),
                Optional.of(index), properties, Optional.of("num")));
        StaticIndexPartitions edges = new StaticIndexPartitions(relationships);
        List<GraphEdgeSchema> all = Arrays.asList(at("Dragon", GlobalConstants._ID, __.start().has(T.label, "Dragon"), edges),
                at("Flight", "num", __.start().has("num", new ExistsP<>()), edges));
        return new GraphElementSchemaProvider.Impl(nodes, everySource ? all : all.subList(label.equals("Flight") ? 1 : 0, label.equals("Flight") ? 2 : 1));
    }

    /** a Field relationship to a Derived entity, as GraphElementSchemaProviderJsonFactory makes it */
    private GraphEdgeSchema at(String source, String idField, Traversal<?, ?> constraint, StaticIndexPartitions index) {
        return new GraphEdgeSchema.Impl("At", new GraphElementConstraint.Impl(constraint),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(idField), Optional.of(source),
                        Collections.emptyList(), Optional.empty(), Optional.of(index))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("airport"), Optional.of("Airport"), Arrays.asList(
                        new GraphRedundantPropertySchema.Impl(typeOfTheEnd ? "type" : "city", "airportCity", "string"),
                        new GraphRedundantPropertySchema.Impl("power", "power", "int")), Optional.empty(), Optional.empty())),
                Direction.OUT, Optional.empty(), Optional.empty(), Optional.of(index), Collections.emptyList(),
                new HashSet<>(Arrays.asList(GraphEdgeSchema.Application.endA, GraphEdgeSchema.Application.endB)));
    }

    private TraversalCursorContext context(AsgAggregation aggregation) throws Exception {
        Ontology ontology = ontology();
        GraphElementSchemaProvider schema = schema();
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setElasticGraphDefaultSearchSize(100_000);
        configuration.setElasticGraphMaxSearchSize(100_000);
        configuration.setElasticGraphScrollSize(1000);
        configuration.setElasticGraphScrollTime(60_000);
        UniGraphConfiguration bulks = new UniGraphConfiguration();
        bulks.setBulkMax(1000);
        bulks.setBulkStart(1000);
        ProfilingClient profiling = new ProfilingClient(counting);
        GraphTraversalSource g = new M1ElasticUniGraphProvider(profiling, configuration, bulks, o -> schema,
                c -> SearchOrderProvider.of(SearchOrderProvider.EMPTY, SearchType.DEFAULT), new MetricRegistry())
                .getGraph(ontology).traversal();
        Constraint nodes = constraint(label, condition);
        GraphTraversal<?, ?> node = !hop ? selected(g.V().as("d").has(CONSTRAINT, nodes), aggregation)
                : fromTheEnd ? fromTheEnd(g, aggregation, nodes, constraint("At", null), constraint("Airport", endCondition))
                : fromTheNode(g, aggregation, nodes, constraint("At", null), constraint("Airport", endCondition));
        node.asAdmin().getSideEffects().register(CONTEXT, () -> PointInTimes.cursorContext("countQuery", "1"), null);
        Rel at = new Rel(2, "At", Rel.Direction.R, "r", 3);
        ETyped airport = new ETyped(3, "a", "Airport", 0);
        AsgQuery query = AsgQuery.Builder.start("q", "o").next(AsgQuery.Builder.typed(1, label, "d")).build();
        EntityOp node1 = new EntityOp(new AsgEBase<>(new ETyped(1, "d", label, 0)));
        Plan plan = new Plan(node1);
        if (hop) {
            query = AsgQuery.Builder.start("q", "o").next(AsgQuery.Builder.typed(1, label, "d")).next(new AsgEBase<>(at))
                    .next(new AsgEBase<>(airport)).build();
            EntityOp end = new EntityOp(new AsgEBase<>(airport));
            plan = fromTheEnd ? new Plan(end, new RelationOp(new AsgEBase<>(new Rel(2, "At", Rel.Direction.L, "r", 3))), node1)
                    : new Plan(node1, new RelationOp(new AsgEBase<>(at)), end);
        }
        query.setAggregation(aggregation);
        QueryResource resource = new QueryResource(null, null, query, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "countQuery", "q", false, 1L, 60_000),
                new PlanWithCost<>(plan, null));
        return new TraversalCursorContext(profiling, schema, null, ontology, resource, new CreatePathsCursorRequest(), "1", null,
                (Traversal<?, Path>) (Traversal<?, ?>) node.path());
    }

    private static Constraint constraint(String label, Traversal<?, ?> condition) {
        return Constraint.by(condition == null ? __.start().has(T.label, label) : __.start().and(__.start().has(T.label, label), condition));
    }

    /** the airport only if the query returns it, as the planner does: the engine then reads the relationship from the node */
    private static GraphTraversal<?, ?> selected(GraphTraversal<?, ?> node, AsgAggregation aggregation) {
        for (String[] property : PROPERTIES) {
            if (!property[0].equals("airport") || aggregation.getColumns().stream().anyMatch(column -> "airport".equals(column.getProperty()))) {
                node.has(property[0], SelectP.raw(property[0]));
            }
        }
        return node;
    }

    /** the planner's walk from the node: its search, the relationships of its documents, the check of the derived ends */
    private static GraphTraversal<?, ?> fromTheNode(GraphTraversalSource g, AsgAggregation aggregation, Constraint node,
                                                      Constraint relationship, Constraint end) {
        return selected(g.V().as("d").has(CONSTRAINT, node), aggregation).outE().as("d-->a").has(CONSTRAINT, relationship)
                .has("airportCity", SelectP.raw("airportCity")).has("power", SelectP.raw("power"))
                .otherV().outE(GlobalConstants.Labels.PROMISE_FILTER).has(CONSTRAINT, end).otherV().as("a");
    }

    /** the planner's walk from the derived end: the values of the field, the documents that hold them, the check of the nodes */
    private static GraphTraversal<?, ?> fromTheEnd(GraphTraversalSource g, AsgAggregation aggregation, Constraint node,
                                                      Constraint relationship, Constraint end) {
        return selected(g.V().as("a").has(CONSTRAINT, end).inE().as("a<--d").has(CONSTRAINT, relationship)
                .otherV().outE(GlobalConstants.Labels.PROMISE_FILTER).has(CONSTRAINT, node), aggregation).otherV().as("d");
    }

    /** a new index of nodes of this type; a Flight's id is its place, if the document names none */
    private static void nodes(String source, String... documents) {
        client.admin().indices().prepareDelete(INDEX).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        String[] all = documents.clone();
        for (int i = 0; i < all.length && source.equals("Flight"); i++) {
            all[i] = all[i].startsWith("'num'") ? all[i] : "'num':'" + i + "'" + (all[i].isEmpty() ? "" : "," + all[i]);
        }
        // an event index has no type field
        index((source.equals("Flight") ? FIELDS.substring(FIELDS.indexOf(",") + 1) : FIELDS) + NAME + AIRPORT, all);
    }

    /** the cursor's table for (d:source)-[:At]->(a:Airport), the same as the fold's from either end */
    private String hop(String source, boolean byOpenSearch, Column... columns) throws Exception {
        hop(source, true);
        String rows = both(columns(columns), byOpenSearch).getRows().toString();
        hop(source, false);
        assertEquals("from either end", rows, both(columns(columns), byOpenSearch).getRows().toString());
        return rows;
    }

    private void hop(String source, boolean fromTheEnd) {
        this.hop = true;
        this.label = source;
        this.fromTheEnd = fromTheEnd;
    }

    private static Column end(String property) {
        return Column.key("a." + property, "a", property);
    }

    /** the matches of the pattern itself, without an aggregate, as {@code node-airport} */
    private String matches(String source, boolean fromTheEnd) throws Exception {
        hop(source, fromTheEnd);
        List<String> matches = new ArrayList<>();
        context(columns(COUNT)).getTraversal().forEachRemaining(path ->
                matches.add(((Vertex) path.get("d")).id() + "-" + ((Vertex) path.get("a")).id()));
        Collections.sort(matches);
        return matches.toString();
    }

    private static TableQueryResult read(com.yangdb.fuse.dispatcher.cursor.Cursor<?> cursor, OnBreach onBreach) {
        return (TableQueryResult) new BudgetScope(new TraversalBudget(null, null, null, null, onBreach)).forAggregate()
                .run(() -> cursor.getNextResults(100_000));
    }

    private AggregateCursor cursor(AsgAggregation aggregation) throws Exception {
        return (AggregateCursor) new AggregateCursor.Factory(null, maxGroups).createCursor(context(aggregation));
    }

    private AggregateCursor foldOf(AsgAggregation aggregation) throws Exception {
        TraversalCursorContext context = context(aggregation);
        return new AggregateCursor(context, new PathsTraversalCursor(context), maxGroups, Long.MAX_VALUE,
                AggregateCursor.stored(new HashSet<>(Arrays.asList("name", "color", "power", "serial", "weight", "height", "born")),
                        client.admin().indices().prepareGetMappings(INDEX).get().mappings().values()), null);
    }

    /** the cursor's table, checked against that of the fold alone; {@code byOpenSearch}: no document was read for it */
    private TableQueryResult both(AsgAggregation aggregation, boolean byOpenSearch) throws Exception {
        return both(aggregation, byOpenSearch, 0);
    }

    /** @param tolerance how far a decimal may be from the fold's, relative to it; 0: the tables are equal */
    private TableQueryResult both(AsgAggregation aggregation, boolean byOpenSearch, double tolerance) throws Exception {
        TableQueryResult fold = read(foldOf(aggregation), OnBreach.truncate);
        AggregateCursor cursor = cursor(aggregation);
        counting.requests.clear();
        TableQueryResult table = read(cursor, OnBreach.truncate);
        if (tolerance == 0) {
            assertEquals("the fold's table", fold.getRows(), table.getRows());
        } else {
            assertClose(fold.getRows(), table.getRows(), tolerance);
        }
        assertEquals(fold.getColumns(), table.getColumns());
        assertEquals(fold.getTruncated() == null, table.getTruncated() == null);
        boolean readDocuments = counting.requests.stream().anyMatch(r -> !(r instanceof SearchRequest)
                || ((SearchRequest) r).source().size() != 0);
        assertEquals("counted by OpenSearch", byOpenSearch, !readDocuments);
        return table;
    }

    private static void assertClose(List<List<Object>> fold, List<List<Object>> table, double tolerance) {
        assertEquals("the fold's groups", fold.size(), table.size());
        for (int row = 0; row < fold.size(); row++) {
            for (int i = 0; i < fold.get(row).size(); i++) {
                Object exact = fold.get(row).get(i);
                if (exact instanceof Double) {
                    assertEquals(fold.get(row).toString(), (Double) exact, (Double) table.get(row).get(i), Math.abs((Double) exact) * tolerance);
                } else {
                    assertEquals(fold.get(row).toString(), exact, table.get(row).get(i));
                }
            }
        }
    }

    private String pushed(Column... columns) throws Exception {
        return both(columns(columns), true).getRows().toString();
    }

    private String folded(Column... columns) throws Exception {
        return both(columns(columns), false).getRows().toString();
    }
    //endregion

    //region Counted by OpenSearch
    @Test
    public void testWithoutKeysTheNodesAreOneRowAlsoWhenThereAreNone() throws Exception {
        index(FIELDS + NAME);
        assertEquals("[[0, 0]]", pushed(COUNT, having("power")));
        assertEquals("[]", pushed(key("color"), COUNT));
        add(0, "'power':1", "", "'power':null", "'power':[]", "'power':[3,4]");
        assertEquals("a value or an array of values", "[[5, 2]]", pushed(COUNT, having("power")));
        assertEquals("count(d) is count(*)", "[[5]]", pushed(new Column("n", Function.count, false, "d", null)));
    }

    @Test
    public void testEveryKeyTypeAndTheGroupWithoutAValue() throws Exception {
        index(FIELDS + NAME, "'name':'a','color':'Red Hot','power':3,'serial':10,'weight':0.1,'born':'2020-01-02'",
                "'name':'a','color':'Red Hot','power':'3','serial':10.0,'weight':'0.1','born':'2020-01-02 00:00:00'",
                "'name':'','color':'red','power':-1,'serial':'11','weight':2,'born':1577923200000", "", "'name':null,'height':0.1");
        assertEquals("[[, 1], [a, 2], [null, 2]]", pushed(key("name"), COUNT));
        assertEquals("[[Red Hot, 2], [red, 1], [null, 2]]", pushed(key("color"), COUNT));
        assertEquals("[[-1, 1], [3, 2], [null, 2]]", pushed(key("power"), COUNT));
        assertEquals("[[10, 2], [11, 1], [null, 2]]", pushed(key("serial"), COUNT));
        assertEquals("[[0.1, 2], [2.0, 1], [null, 2]]", pushed(key("weight"), COUNT));
        assertEquals("[[2020-01-02T00:00:00.000Z, 3], [null, 2]]", pushed(key("born"), COUNT));
        assertEquals("columns in the RETURN's order, several keys and counts", "[[1, -1, 0, ], [2, 3, 0, a], [2, null, 1, null]]",
                pushed(COUNT, key("power"), having("height"), key("name")));
    }

    @Test
    public void testNumbersAsTheIndexCutsOrReadsThem() throws Exception {
        index(FIELDS + NAME, "'power':1.9", "'power':1", "'power':'1.2'", "'power':''", "'power':' 1 '", "'weight':'','power':[1,null]");
        assertEquals("[[1, 5], [null, 1]]", pushed(key("power"), COUNT));
        assertEquals("[[null, 6]]", pushed(key("weight"), COUNT));
    }

    @Test
    public void testOrderSkipAndLimitTakeTheSameGroups() throws Exception {
        index(FIELDS + NAME, "'name':'b'", "'name':'a'", "'name':'c'", "'name':'c'", "", "'name':'B'");
        for (Object[] c : new Object[][]{
                {Collections.emptyList(), "[[a, 1], [b, 1]]"},
                {Collections.singletonList(new Order(0, false)), "[[a, 1], [b, 1]]"},
                {Collections.singletonList(new Order(0, true)), "[[c, 2], [b, 1]]"},
                {Collections.singletonList(new Order(1, true)), "[[B, 1], [a, 1]]"},
                {Arrays.asList(new Order(1, false), new Order(0, true)), "[[c, 2]]"}}) {
            long skip = c[1].equals("[[c, 2]]") ? 4 : 1;
            assertEquals(c[1], both(new AsgAggregation(Arrays.asList(key("name"), COUNT), (List<Order>) c[0], skip, 2L), true)
                    .getRows().toString());
        }
    }

    @Test
    public void testTheConditionsAndAFilterEntitysQueryAreInTheSearch() throws Exception {
        index(FIELDS + NAME, "'name':'a','power':10", "'name':'a','power':60", "'name':'b','power':70", "'name':'c','power':50");
        condition = __.start().has("power", P.lt(65));
        assertEquals("[[a, 2], [c, 1]]", pushed(key("name"), COUNT));
        label = "Strong";
        condition = null;
        assertEquals("[[a, 1], [b, 1], [c, 1]]", pushed(key("name"), COUNT));
        condition = __.start().has("name", Text.prefix("a"));
        assertEquals("[[1]]", pushed(COUNT));
    }

    @Test
    public void testMoreGroupsThanAnOpenSearchPageOfHitsAreAllThere() throws Exception {
        String[] documents = new String[3000];
        for (int i = 0; i < documents.length; i++) {
            documents[i] = "'serial':" + i % 1500 + ",'power':" + i % 2;
        }
        index(FIELDS + NAME, documents);
        maxGroups = 1500;
        assertEquals("exactly maxGroups groups", 1500, both(columns(key("serial"), key("power"), COUNT), true).getSize());
        assertEquals("[[0, 1500], [1, 1500]]", pushed(key("power"), COUNT));
    }

    @Test
    public void testAConsistentCursorCountsItsPointInTime() throws Exception {
        index(FIELDS + NAME, "'name':'a'", "'name':'b'");
        openPointInTime();
        add(2, "'name':'a'");
        assertEquals("[[a, 1], [b, 1]]", pushed(key("name"), COUNT));
        PointInTimes.releaseQuery("countQuery");
        assertEquals("[[a, 2], [b, 1]]", pushed(key("name"), COUNT));
    }

    @Test
    public void testTheProfileShowsOneCountOnTheNodesStep() throws Exception {
        index(FIELDS + NAME, "'name':'a'", "'name':'b'");
        AggregateCursor cursor = cursor(columns(key("name"), COUNT));
        ProfileScope profile = ProfileScope.open(ProfileScope.PAGE);
        try {
            read(cursor, OnBreach.truncate);
        } finally {
            profile.close();
        }
        profile.attach("q", "1", "1", new PlanWithCost<>(new Plan(new EntityOp(new AsgEBase<>(new ETyped(1, "d", "Dragon", 0)))), null));
        QueryProfile.Step step = profile.toProfile().getSteps().get(0);
        assertEquals(Collections.singletonMap(ProfilingClient.COUNT, 1), step.getRequests());
        assertEquals(2, step.getTotalHits());
    }
    //endregion

    //region Measured by OpenSearch
    @Test
    public void testASumAvgMinAndMaxOfWholeNumbersPerGroup() throws Exception {
        index(FIELDS + NAME, "'name':'a','power':3", "'name':'a','power':4", "'name':'a'", "'name':'b','power':null", "'power':-5");
        assertEquals("a sum is a whole number, an avg a decimal; of no value they are 0 and null",
                "[[a, 7, 3.5, 3, 4], [b, 0, null, null, null], [null, -5, -5.0, -5, -5]]", pushed(all("power", key("name"))));
        assertEquals("[[2, 0.6666666666666666, -5, 4]]", pushed(all("power")));
        assertEquals("a property in several columns, beside counts and in the RETURN's order", "[[4, 3, a, 2, 7], [null, 1, b, 0, 0], [-5, 1, null, 1, -5]]",
                pushed(of(Function.max, "power"), COUNT, key("name"), having("power"), of(Function.sum, "power")));
    }

    @Test
    public void testOfNoNodesASumIsZeroAndTheOthersAreNull() throws Exception {
        index(FIELDS + NAME);
        assertEquals("[[0, null, null, null]]", pushed(all("serial")));
        assertEquals("[[null, null, null, null]]", pushed(of(Function.min, "weight"), of(Function.max, "weight"), of(Function.min, "born"),
                of(Function.max, "born")));
        assertEquals("[[0.0, null, null, null]]", pushed(all("weight")));
        assertEquals("[[0.0, null]]", pushed(of(Function.sum, "height"), of(Function.avg, "height")));
        assertEquals("[]", pushed(all("power", key("name"))));
    }

    @Test
    public void testNumbersAreMeasuredAsTheIndexHoldsThem() throws Exception {
        index(FIELDS + NAME, "'power':1.9,'weight':'0.5'", "'power':'2','weight':-0.0", "'power':' 3 ','weight':1e2", "'power':'','weight':''",
                "'power':[4,null],'weight':[[7]]", "'power':-1.9");
        assertEquals("[[9, 1.8, -1, 4]]", pushed(all("power")));
        assertEquals("[[107.5, 26.875, 0.0, 100.0]]", pushed(all("weight")));
    }

    @Test
    public void testASumAndAvgOfDecimalsPerGroup() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'name':'a','weight':0.5,'height':0.1,'airport':'JFK'", "'name':'a','weight':2,'height':0.1,'airport':'JFK'",
                "'name':'a','height':0.1", "'name':'b'", "'weight':-3.25,'airport':'LHR'");
        assertEquals("[[a, 2.5, 1.25, 0.5, 2.0], [b, 0.0, null, null, null], [null, -3.25, -3.25, -3.25, -3.25]]", pushed(all("weight", key("name"))));
        assertEquals("a float is added as the 32 bits the index holds", "[[" + 0.1f * 3d + ", " + (double) 0.1f + "]]",
                pushed(of(Function.sum, "height"), of(Function.avg, "height")));
        assertEquals("[[JFK, 2.5, 1.25, 0.5, 2.0], [LHR, -3.25, -3.25, -3.25, -3.25]]", hop("Dragon", true, all("weight", end("id"))));
    }

    /** the last digits may differ, as the docs say: the rows of both ways are compared with that tolerance, not as equal */
    @Test
    public void testASumAndAvgOfManyDecimalsDifferFromTheFoldInTheLastDigitsOnly() throws Exception {
        java.util.Random random = new java.util.Random(115);
        String[] documents = new String[2500];
        for (int i = 0; i < documents.length; i++) {
            documents[i] = "'name':'n" + random.nextInt(40) + "','power':" + random.nextInt(2)
                    + (random.nextInt(5) == 0 ? "" : ",'weight':" + random.nextDouble() * Math.pow(10, random.nextInt(30) - 15))
                    + (random.nextInt(5) == 0 ? "" : ",'height':" + (random.nextInt(100_000) - 20_000) / 100.0);
        }
        index(FIELDS + NAME, documents);
        for (Column[] keys : new Column[][]{{}, {key("name")}, {key("name"), key("power")}}) {
            List<Column> columns = new ArrayList<>(Arrays.asList(keys));
            columns.addAll(Arrays.asList(of(Function.sum, "weight"), of(Function.avg, "weight"), having("weight")));
            both(columns(columns.toArray(new Column[0])), true, 1e-15);
            columns.addAll(Arrays.asList(of(Function.sum, "height"), of(Function.avg, "height")));
            both(columns(columns.toArray(new Column[0])), true, 1e-9);
        }
    }

    @Test
    public void testTheEarliestAndTheLatestDateAreIso8601InUtc() throws Exception {
        index(FIELDS + NAME, "'name':'a','born':'2020-01-02'", "'name':'a','born':'1969-12-31 23:59:59'", "'name':'a','born':1577923200001",
                "'name':'b'", "'name':'c','born':253402300800000", "'name':'c','born':'9999-12-31'");
        assertEquals("[[a, 1969-12-31T23:59:59.000Z, 2020-01-02T00:00:00.001Z], [b, null, null], "
                        + "[c, 9999-12-31T00:00:00.000Z, +10000-01-01T00:00:00.000Z]]",
                pushed(key("name"), of(Function.min, "born"), of(Function.max, "born")));
        assertEquals("ordered as dates, not as text", "[[c, +10000-01-01T00:00:00.000Z], [a, 2020-01-02T00:00:00.001Z]]",
                both(new AsgAggregation(Arrays.asList(key("name"), of(Function.max, "born")), Collections.singletonList(new Order(1, true)), 1, 2L), true)
                        .getRows().toString());
    }

    @Test
    public void testMeasuredGroupsAreOrderedByTheirNumbersWithSkipAndLimit() throws Exception {
        index(FIELDS + NAME, "'name':'a','power':10", "'name':'b','power':9", "'name':'c'", "'name':'d','power':9", "'name':'e','power':100");
        for (Object[] c : new Object[][]{{false, 0L, 2L, "[[b, 9.0], [d, 9.0]]"}, {true, 0L, 2L, "[[c, null], [e, 100.0]]"},
                {false, 3L, null, "[[e, 100.0], [c, null]]"}}) {
            assertEquals(c[3], both(new AsgAggregation(Arrays.asList(key("name"), of(Function.avg, "power")),
                    Collections.singletonList(new Order(1, (Boolean) c[0])), (Long) c[1], (Long) c[2]), true).getRows().toString());
        }
    }

    @Test
    public void testTheConditionsAndTheSnapshotApplyToMeasures() throws Exception {
        index(FIELDS + NAME, "'name':'a','power':10", "'name':'a','power':60", "'name':'b','power':70");
        condition = __.start().has("power", P.lt(65));
        assertEquals("[[a, 70, 35.0, 10, 60]]", pushed(all("power", key("name"))));
        label = "Strong";
        assertEquals("a Filter entity's own query", "[[60, 60.0, 60, 60]]", pushed(all("power")));
    }

    @Test
    public void testEveryMeasureOfManyDocumentsEqualsTheFold() throws Exception {
        java.util.Random random = new java.util.Random(18);
        String[] documents = new String[2500];
        for (int i = 0; i < documents.length; i++) {
            documents[i] = "'name':'n" + random.nextInt(40) + "'"
                    + (random.nextInt(5) == 0 ? "" : ",'power':" + (random.nextInt() >> random.nextInt(31)))
                    + (random.nextInt(5) == 0 ? "" : ",'serial':" + random.nextLong() / (1L << 24))
                    + (random.nextInt(5) == 0 ? "" : ",'weight':" + random.nextGaussian() * Math.pow(10, random.nextInt(30) - 15))
                    + (random.nextInt(5) == 0 ? "" : ",'born':" + random.nextInt() * 1000L);
        }
        index(FIELDS + NAME, documents);
        for (Column[] keys : new Column[][]{{}, {key("name")}, {key("name"), key("power")}}) {
            maxGroups = 5000;
            pushed(all("power", keys));
            pushed(all("serial", keys));
            for (String property : Arrays.asList("weight", "born")) {
                List<Column> columns = new ArrayList<>(Arrays.asList(keys));
                columns.addAll(Arrays.asList(of(Function.min, property), of(Function.max, property), having(property)));
                pushed(columns.toArray(new Column[0]));
            }
        }
    }
    //endregion

    //region One hop to a derived end
    @Test
    public void testAHopToADerivedEndIsCountedByTheFieldThatHoldsItsId() throws Exception {
        for (String source : Arrays.asList("Flight", "Dragon")) {
            nodes(source, "'airport':'JFK','airportCity':'New York'", "'airport':'LHR','airportCity':'London'",
                    "'airport':'JFK','airportCity':'New York'", "", "'airport':null", "'airport':[]");
            assertEquals("no airport is no match, not a group", "[[JFK, 2], [LHR, 1]]", hop(source, true, end("id"), COUNT));
            assertEquals("[[JFK, New York, 2], [LHR, London, 1]]", hop(source, true, end("id"), end("city"), COUNT));
            assertEquals("count(a), count(a.id) and count(d) are count(*)", "[[3, 3, 3]]", hop(source, true,
                    new Column("a", Function.count, false, "a", null), new Column("ids", Function.count, false, "a", "id"),
                    new Column("d", Function.count, false, "d", null)));
        }
    }

    @Test
    public void testAHopWithoutMatchesIsZeroOrNoRows() throws Exception {
        for (String source : Arrays.asList("Flight", "Dragon")) {
            nodes(source, "");
            assertEquals("[[0]]", hop(source, true, COUNT));
            assertEquals("[]", hop(source, true, end("id"), COUNT));
        }
    }

    @Test
    public void testDocumentsThatShareAnIdAreAMatchEach() throws Exception {
        nodes("Flight", "'num':'1','airport':'JFK'", "'num':'1','airport':'JFK'", "'num':'1','airport':'LHR'");
        assertEquals("[[JFK, 2], [LHR, 1]]", hop("Flight", true, end("id"), COUNT));
        assertEquals("[[3]]", hop("Flight", true, COUNT));
    }

    @Test
    public void testANodeWithTheDocumentsIdIsGroupedMeasuredAndFiltered() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'name':'a','power':3,'airport':'JFK'", "'name':'a','power':4,'airport':'JFK'",
                "'name':'b','power':60,'airport':'JFK'", "'name':'b','power':70,'airport':'LHR'", "'name':'b','power':80");
        assertEquals("[[JFK, 67, 22.333333333333332, 3, 60], [LHR, 70, 70.0, 70, 70]]", hop("Dragon", true, all("power", end("id"))));
        assertEquals("[[a, JFK, 2], [b, JFK, 1], [b, LHR, 1]]", hop("Dragon", true, key("name"), end("id"), COUNT));
        condition = __.start().has("power", P.gt(3));
        assertEquals("[[JFK, 2], [LHR, 1]]", hop("Dragon", true, end("id"), COUNT));
    }

    @Test
    public void testAHopReadsTheSnapshotOfAConsistentCursor() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'airport':'JFK'");
        openPointInTime();
        add(1, "'airport':'JFK'");
        hop("Dragon", false);
        assertEquals("[[JFK, 1]]", pushed(end("id"), COUNT));
        PointInTimes.releaseQuery("countQuery");
        assertEquals("[[JFK, 2]]", hop("Dragon", true, end("id"), COUNT));
    }

    /** Q132: the walk from the derived end starts with a search of its own */
    @Test
    public void testAHopFromTheDerivedEndReadsTheSnapshotOfAConsistentCursor() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'airport':'JFK','airportCity':'New York'", "'airport':'LHR'", "'airport':'CDG'");
        openPointInTime();
        client.prepareDelete(INDEX, "1").setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
        add(2, "'airport':'AMS'");
        add(0, "'airport':'JFK','airportCity':'NYC'");
        hop("Dragon", true);
        GraphTraversal<?, ?> cursor = (GraphTraversal<?, ?>) context(columns(COUNT)).getTraversal();
        List<String> read = new ArrayList<>();
        read.add(nodeAndCity((Path) cursor.next()));
        add(0, "'airport':'AMS'", "'airport':'AMS'", "'airport':'AMS'");
        cursor.forEachRemaining(path -> read.add(nodeAndCity((Path) path)));
        Collections.sort(read);
        assertEquals("[0-JFK New York, 1-LHR null, 2-CDG null]", read.toString());
        PointInTimes.releaseQuery("countQuery");
        assertEquals("[0-AMS, 1-AMS, 2-AMS]", matches("Dragon", true));
    }

    private static String nodeAndCity(Path path) {
        Vertex airport = path.get("a");
        return ((Vertex) path.get("d")).id() + "-" + airport.id() + " " + airport.property("city").orElse(null);
    }

    @Test
    public void testManyHopsEqualTheFold() throws Exception {
        java.util.Random random = new java.util.Random(18);
        String[] documents = new String[2500];
        for (int i = 0; i < documents.length; i++) {
            int airport = random.nextInt(300);
            documents[i] = "'num':'" + random.nextInt(2000) + "','name':'n" + random.nextInt(5) + "','power':" + random.nextInt(1000)
                    + (random.nextInt(5) == 0 ? "" : ",'airport':'A" + airport + "'" + (airport % 7 == 0 ? "" : ",'airportCity':'c" + airport % 40 + "'"));
        }
        nodes("Flight", documents);
        maxGroups = 5000;
        hop("Flight", true, COUNT);
        hop("Flight", true, end("id"), end("city"), COUNT);
        nodes("Dragon", Arrays.stream(documents).map(document -> document.substring(document.indexOf("'name'"))).toArray(String[]::new));
        hop("Dragon", true, end("id"), end("city"), COUNT);
        hop("Dragon", true, all("power", end("id"), key("name")));
    }

    @Test
    public void testADocumentWithSeveralIdsOfAnEndIsLeftToTheFold() throws Exception {
        for (String source : Arrays.asList("Flight", "Dragon")) {
            nodes(source, "'airport':['JFK','LHR']", "'airport':'JFK'");
            assertEquals("[[JFK, 2], [LHR, 1]]", hop(source, false, end("id"), COUNT));
            assertEquals("[[3]]", hop(source, false, COUNT));
            nodes(source, "'airport':['JFK','JFK']", "'airport':'JFK'");
            assertEquals("equal ids are one match", "[[JFK, 2]]", hop(source, true, end("id"), COUNT));
        }
        nodes("Flight", "'num':['1','3'],'airport':'JFK'");
        hop("Flight", true);
        folded(end("id"), COUNT);
    }

    @Test
    public void testAnIdTheDocumentWritesAsANumberIsItsText() throws Exception {
        nodes("Flight", "'num':5,'airport':'7'", "'num':'5','airport':7", "'num':6,'airport':true");
        assertEquals("[[7, 2], [true, 1]]", hop("Flight", true, end("id"), COUNT));
        assertEquals("[[3]]", hop("Flight", true, COUNT));
    }

    @Test
    public void testAPlainHopFindsWholeNumbersAndBooleansThatDocumentsWriteWithoutQuotes() throws Exception {
        for (String type : Arrays.asList("keyword", "long")) {
            for (String[] ids : new String[][]{{"'5'", "'7'"}, {"'5'", "7"}, {"5", "'7'"}, {"5", "7"}, {"5", "[7,8]"}}) {
                numbered(type, "'num':" + ids[0] + ",'airport':" + ids[1]);
                String expected = ids[1].startsWith("[") ? "[5-7, 5-8]" : "[5-7]";
                assertEquals(type + " from the node " + Arrays.toString(ids), expected, matches("Flight", false));
                assertEquals(type + " from the end " + Arrays.toString(ids), expected, matches("Flight", true));
            }
        }
        numbered("keyword", "'num':'a','airport':true", "'num':false,'airport':'JFK'");
        assertEquals("[a-true, false-JFK]", matches("Flight", false));
        assertEquals("[a-true, false-JFK]", matches("Flight", true));
        nodes("Dragon", "'airport':7", "'airport':'7'");
        assertEquals("a document's own id is always text", "[0-7, 1-7]", matches("Dragon", false));
        assertEquals("[0-7, 1-7]", matches("Dragon", true));
    }

    @Test
    public void testAPlainHopFromTheEndTakesNoDecimalForAnotherId() throws Exception {
        numbered("keyword", "'num':'a','airport':1.10", "'num':'b','airport':'1.1'", "'num':'c','airport':'1.10'");
        assertEquals("a is of 1.10, which its document's reader calls 1.1", "[b-1.1, c-1.10]", matches("Flight", true));
        numbered("double", "'num':1.5,'airport':2.5");
        assertEquals("[]", matches("Flight", false));
        assertEquals("[]", matches("Flight", true));
        numbered("keyword", "'num':'a','airport':1.5");
        hop("Flight", true);
        assertEquals("[]", folded(end("id"), COUNT));
        hop("Flight", false);
        assertEquals("[[1.5, 1]]", folded(end("id"), COUNT));
    }

    @Test
    public void testANullInAnArrayOfIdsIsNoId() throws Exception {
        for (String num : Arrays.asList("'5'", "5")) {
            numbered("keyword", "'num':" + num + ",'airport':['JFK',null]", "'num':'6','airport':[null]");
            assertEquals("[5-JFK]", matches("Flight", false));
            assertEquals("[5-JFK]", matches("Flight", true));
            assertEquals("[[JFK, 1]]", hop("Flight", true, end("id"), COUNT));
        }
        numbered("keyword", "'num':[null,'5'],'airport':[null,'JFK']");
        assertEquals("[5-JFK]", matches("Flight", false));
        assertEquals("[5-JFK]", matches("Flight", true));
        assertEquals("[[JFK, 1]]", hop("Flight", true, end("id"), COUNT));
    }

    /** new Flights, whose ids and airports are of this field type */
    private static void numbered(String type, String... documents) {
        client.admin().indices().prepareDelete(INDEX).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        index(FIELDS.substring(FIELDS.indexOf(",") + 1) + NAME + ",'num':{'type':'" + type + "'},'airport':{'type':'" + type
                + "'},'airportCity':{'type':'keyword'}", documents);
    }

    @Test
    public void testARelationshipReadFromAFilteredAliasIsLeftToTheFold() throws Exception {
        nodes("Flight", "'power':1,'airport':'JFK'", "'power':5,'airport':'JFK'");
        client.admin().indices().prepareAliases().addAlias(INDEX, INDEX + "_strong", QueryBuilders.rangeQuery("power").gte(3)).get();
        relationships = INDEX + "_strong";
        assertEquals("[[JFK, 1]]", hop("Flight", false, end("id"), COUNT));
        assertEquals("[[1]]", hop("Flight", false, COUNT));
    }

    @Test
    public void testTheTypeOfTheEndIsItsEntitysNotAFieldsValue() throws Exception {
        typeOfTheEnd = true;
        nodes("Flight", "'airport':'JFK','airportCity':'hub'");
        assertEquals("[[JFK, Airport, 1]]", hop("Flight", false, end("id"), end("type"), COUNT));
    }

    @Test
    public void testAPropertyOfADerivedEndNeedsItsIdAndOneValuePerId() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'airport':'JFK','airportCity':'New York'", "'airport':'JFK','airportCity':'New York'",
                "'airport':'LGA','airportCity':'New York'");
        assertEquals("[[New York, 3]]", hop("Dragon", false, end("city"), COUNT));
        assertEquals("not a key", "[[3]]", hop("Dragon", false, new Column("n", Function.count, false, "a", "city")));
        assertEquals("[[JFK, New York, 2], [LGA, New York, 1]]", hop("Dragon", true, end("id"), end("city"), COUNT));
        add(1, "'airport':'JFK'");
        // the two plans take the city from different documents, so each is compared with its own fold only
        for (boolean fromTheEnd : new boolean[]{true, false}) {
            hop("Dragon", fromTheEnd);
            folded(end("id"), end("city"), COUNT);
        }
    }

    @Test
    public void testAPropertyOfADerivedEndMayComeFromADocumentThatIsNotCounted() throws Exception {
        nodes("Dragon", "'power':1,'airport':'JFK','airportCity':'New York'", "'power':5,'airport':'JFK','airportCity':'NYC'");
        condition = __.start().has("power", P.gt(3));
        for (boolean fromTheEnd : new boolean[]{true, false}) {
            hop("Dragon", fromTheEnd);
            folded(end("id"), end("city"), COUNT);
        }
        condition = null;
        nodes("Dragon", "'airport':'JFK','airportCity':'New York'");
        everySource = true;
        assertEquals("an Airport may come from a Flight too", "[[JFK, New York, 1]]", hop("Dragon", false, end("id"), end("city"), COUNT));
        assertEquals("[[JFK, 1]]", hop("Dragon", true, end("id"), COUNT));
    }

    @Test
    public void testTheFieldOfTheEndsIdAsAPropertyOfTheNodeToo() throws Exception {
        nodes("Dragon", "'airport':'JFK','airportCity':'New York'");
        assertEquals("[[JFK, JFK, 1]]", hop("Dragon", true, key("airport"), end("id"), COUNT));
        for (boolean fromTheEnd : new boolean[]{true, false}) {
            hop("Dragon", fromTheEnd);
            folded(key("airport"), end("id"), end("city"), COUNT);
        }
    }

    @Test
    public void testAnEventIndexWithATypeFieldIsLeftToTheFold() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'num':'1','airport':'JFK'", "'num':'2','airport':'JFK','type':'Dragon'");
        hop("Flight", true);
        assertEquals("the second document is a Dragon", "[[JFK, 1]]", folded(end("id"), COUNT));
        client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
        client.admin().indices().prepareCreate(INDEX).setMapping(("{'dynamic':false,'properties':{" + (NAME + AIRPORT).substring(1) + "}}")
                .replace('\'', '"')).get();
        add(0, "'num':'1','airport':'JFK'", "'num':'2','airport':'JFK','type':'Dragon'");
        assertEquals("the mapping doesn't show the type", "[[JFK, 1]]", folded(end("id"), COUNT));
    }

    @Test
    public void testWhatDocumentsWithOneIdMayMixUpIsLeftToTheFold() throws Exception {
        nodes("Flight", "'num':'1','power':1,'airport':'JFK'", "'num':'2','power':5,'airport':'JFK'");
        assertEquals("[[1, 1], [5, 1]]", hop("Flight", false, key("power"), COUNT));
        assertEquals("[[JFK, 6]]", hop("Flight", false, end("id"), of(Function.sum, "power")));
        condition = __.start().has("power", P.gt(1));
        assertEquals("[[JFK, 1]]", hop("Flight", false, end("id"), COUNT));
    }

    @Test
    public void testAConditionOnTheEndDistinctAndIdsOfTheNodeAreLeftToTheFold() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'airport':'JFK'", "'airport':'LHR'");
        assertEquals("[[0, 1], [1, 1]]", hop("Dragon", false, key("id"), COUNT));
        assertEquals("[[2]]", hop("Dragon", false, new Column("n", Function.count, true, "a", null)));
        endCondition = __.start().has("id", "JFK");
        assertEquals("[[JFK, 1]]", hop("Dragon", false, end("id"), COUNT));
    }

    @Test
    public void testAnIdFieldIndexedAsAnotherValueIsLeftToTheFold() throws Exception {
        for (String airport : Arrays.asList("'type':'keyword','ignore_above':5", "'type':'keyword','normalizer':'lowercase'", "'type':'long'")) {
            index(FIELDS.substring(FIELDS.indexOf(",") + 1) + NAME + AIRPORT.replace("'airport':{'type':'keyword'}", "'airport':{" + airport + "}"), "'num':'1','airport':'12'");
            hop("Flight", false);
            assertEquals(airport, "[[12, 1]]", folded(end("id"), COUNT));
            client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
        }
        nodes("Flight", "'num':'1','airport':'1.10'");
        assertEquals("[[1.10, 1]]", hop("Flight", false, end("id"), COUNT));
        assertEquals("[[1]]", hop("Flight", true, COUNT));
    }

    @Test
    public void testPastMaxGroupsAHopIsAnsweredInPartByTheFold() throws Exception {
        index(FIELDS + NAME + AIRPORT, "'airport':'A'", "'airport':'B'", "'airport':'C'");
        maxGroups = 2;
        hop("Dragon", false);
        assertEquals(BudgetBreach.MAX_GROUPS, both(columns(end("id"), COUNT), false).getTruncated().getBudget());
    }
    //endregion

    //region Left to the fold
    @Test
    public void testDecimalsThatNearlyCancelOutAreLeftToTheFoldWhichRoundsOnce() throws Exception {
        index(FIELDS + NAME, "'weight':1e100,'height':0.1", "'weight':1,'height':0.1", "'weight':-1e100,'height':0.1");
        assertEquals("[[1.0]]", folded(of(Function.sum, "weight")));
        assertEquals("[[0.3333333333333333]]", folded(of(Function.avg, "weight")));
        assertEquals("the min and max of a float", "[[" + (0.1f * 3d) + ", " + (double) 0.1f + ", 0.1, 0.1]]", folded(all("height")));
        assertEquals("not read as a number", "[[3]]", pushed(having("weight")));
        add(3, "'name':'b','weight':0.5", "'name':'b','weight':0.25", "'name':'c','weight':5", "'name':'c','weight':-5");
        assertEquals("one such group is enough, also when its sum is exact", "[[b, 0.75], [c, 0.0], [null, 1.0]]",
                folded(key("name"), of(Function.sum, "weight")));
    }

    @Test
    public void testGroupsAreOrderedByASumOfDecimals() throws Exception {
        index(FIELDS + NAME, "'name':'a','weight':1.5", "'name':'a','weight':1.25", "'name':'b','weight':0.5", "'name':'c','weight':9.75");
        assertEquals("[[c, 9.75], [a, 2.75]]", both(new AsgAggregation(Arrays.asList(key("name"), of(Function.sum, "weight")),
                Collections.singletonList(new Order(1, true)), 0, 2L), true).getRows().toString());
    }

    @Test
    public void testDecimalsThatPassTheRangeOfADoubleAreLeftToTheFold() throws Exception {
        index(FIELDS + NAME, "'name':'a','weight':1e308", "'name':'a','weight':1e308");
        assertRefusedBothWays("sum(d.weight): the sum is outside the range of a double", of(Function.sum, "weight"));
        assertEquals("[[1.0E308]]", folded(of(Function.avg, "weight")));
        add(2, "'name':'a','weight':-1e308");
        assertEquals("on the way only", "[[1.0E308]]", folded(of(Function.sum, "weight")));
    }

    /** Q114: a hand-written mapping may hold a property that the ontology calls a float as a double */
    @Test
    public void testAFloatOfTheOntologyInADoubleFieldIsMeasuredAsTheIndexHoldsIt() throws Exception {
        index(FIELDS.replace("'height':{'type':'float'}", "'height':{'type':'double'}") + NAME,
                "'height':16777217", "'height':16777216", "'height':0.5");
        Stats stats = client.prepareSearch(INDEX).addAggregation(AggregationBuilders.stats("height").field("height")).get()
                .getAggregations().get("height");
        assertEquals(33554433.5, stats.getSum(), 0);
        assertEquals("[[" + stats.getSum() + ", " + stats.getAvg() + ", " + stats.getMin() + ", " + stats.getMax() + "]]", folded(all("height")));
        assertEquals("[[0.5, 1], [1.6777216E7, 1], [1.6777217E7, 1]]", folded(key("height"), COUNT));
    }

    @Test
    public void testWholeNumbersThatADoubleMayRoundAreLeftToTheFold() throws Exception {
        long limit = AggregatePushdown.EXACT_IN_A_DOUBLE;
        index(FIELDS + NAME, "'name':'a','serial':" + limit, "'name':'a','serial':1");
        assertEquals("[[" + (limit + 1) + "]]", folded(of(Function.sum, "serial")));
        assertEquals("[[1]]", folded(of(Function.min, "serial")));
        add(0, "'name':'a','serial':" + (limit - 2));
        assertEquals("one below the limit", "[[" + (limit - 1) + ", " + (limit - 1) / 2.0 + ", 1, " + (limit - 2) + "]]", pushed(all("serial")));
        add(2, "'name':'a','serial':-1");
        assertEquals("with both signs it may have passed the limit on the way", "[[" + (limit - 2) + "]]", folded(of(Function.sum, "serial")));
        assertEquals("[[-1, " + (limit - 2) + "]]", pushed(of(Function.min, "serial"), of(Function.max, "serial")));
        add(0, "'name':'a','serial':" + Long.MAX_VALUE);
        assertEquals("a sum passes the 64 bits on the way only", "[[" + Long.MAX_VALUE + "]]", folded(of(Function.sum, "serial")));
        add(2, "'name':'a'");
        assertRefusedBothWays("sum(d.serial): the sum is outside the range of a 64-bit whole number", of(Function.sum, "serial"));
        assertEquals("[[4.611686018427388E18]]", folded(of(Function.avg, "serial")));
    }

    @Test
    public void testAnArrayOfSeveralValuesOrAMalformedOneHasNoMeasure() throws Exception {
        index(FIELDS.replace("'power':{'type':'integer'", "'power':{'type':'integer','ignore_malformed':true") + NAME,
                "'name':'a','power':[3,3],'weight':[1,2],'born':['2020-01-02','2020-01-03']", "'name':'a','power':1");
        assertEquals("equal values are one value, which the index doesn't show", "[[4, 2.0, 1, 3]]", folded(all("power")));
        assertRefusedBothWays("max(d.weight): a document holds several values", of(Function.max, "weight"));
        assertRefusedBothWays("sum(d.weight): a document holds several values", of(Function.sum, "weight"));
        assertRefusedBothWays("min(d.born): a document holds several values", of(Function.min, "born"));
        add(1, "'name':'a','power':'many'");
        assertRefusedBothWays("avg(d.power): a document holds 'many', and it needs a number", of(Function.avg, "power"));
    }

    private void assertRefusedBothWays(String message, Column column) throws Exception {
        for (AggregateCursor cursor : Arrays.asList(cursor(columns(column)), foldOf(columns(column)))) {
            try {
                read(cursor, OnBreach.truncate);
                fail("expected a refusal");
            } catch (FuseError.FuseErrorException e) {
                assertTrue("HTTP 422", e.getError() instanceof FuseError.Unprocessable);
                assertTrue(e.getMessage(), e.getMessage().startsWith(message));
            }
        }
    }

    @Test
    public void testAnArrayOfSeveralValuesIsOneKeySoTheFoldCounts() throws Exception {
        index(FIELDS + NAME, "'name':['a','b']", "'name':'a'", "'name':['a','a']");
        assertEquals("[[a, 2], [[a, b], 1]]", folded(key("name"), COUNT));
        assertEquals("not a key", "[[3]]", pushed(having("name")));
    }

    @Test
    public void testADocCountAMalformedValueOrARoutingValueIsLeftToTheFold() throws Exception {
        index(FIELDS + NAME + ",'nick':{'type':'integer','ignore_malformed':true}", "'name':'a'", "'name':'a','_doc_count':5");
        assertEquals("[[a, 2]]", folded(key("name"), COUNT));
        add(1, "'name':'a'");
        assertEquals("[[a, 2]]", pushed(key("name"), COUNT));
        add(1, "'name':'a','nick':'x'");
        assertEquals("[[a, 2]]", folded(key("name"), COUNT));
        add(1, "'name':'a'");
        // one id on two shards: the engine's matches hold the node once
        for (String routing : Arrays.asList("1", "2", "3", "4", "5")) {
            document("twice", "'name':'z'").setRouting(routing).setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
        }
        assertEquals("[[a, 2], [z, 1]]", folded(key("name"), COUNT));
    }

    @Test
    public void testAFieldThatIsIndexedAsAnotherValueIsLeftToTheFold() throws Exception {
        for (String name : Arrays.asList("'type':'keyword','ignore_above':3", "'type':'keyword','null_value':'none'",
                "'type':'keyword','normalizer':'lowercase'", "'type':'text'", "'type':'keyword','doc_values':false", "'type':'boolean'")) {
            boolean text = !name.contains("boolean");
            index(FIELDS + ",'name':{" + name + "}", text ? "'name':'Long name'" : "'name':'true'", "'name':null", "");
            assertEquals(name, text ? "[[Long name, 1], [null, 2]]" : "[[true, 1], [null, 2]]", folded(key("name"), COUNT));
            assertEquals(name, "[[1]]", folded(having("name")));
            client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
        }
        index(FIELDS + NAME.replace("}", ",'copy_to':'color'}"), "'name':'a'");
        assertEquals("a copy is not in the document", "[[null, 1]]", folded(key("color"), COUNT));
    }

    @Test
    public void testAValueInAnArrayInAnArrayIsThatValue() throws Exception {
        index(FIELDS + NAME, "'name':[['a']]", "'name':'a'", "'name':[[]]");
        assertEquals("[[a, 2, 2], [null, 1, 0]]", pushed(key("name"), COUNT, having("name")));
    }

    @Test
    public void testDocumentsOlderThanASubFieldAreLeftToTheFold() throws Exception {
        index("'type':{'type':'keyword'},'name':{'type':'text'}", "'name':'a'");
        client.admin().indices().preparePutMapping(INDEX).setSource(
                "{\"properties\":{\"name\":{\"type\":\"text\",\"fields\":{\"keyword\":{\"type\":\"keyword\"}}}}}", XContentType.JSON).get();
        add(1, "'name':'b'");
        assertEquals("[[a, 1], [b, 1]]", folded(key("name"), COUNT));
        assertEquals("[[2]]", folded(having("name")));
        add(0, "'name':'a'");
        assertEquals("[[a, 1], [b, 1]]", pushed(key("name"), COUNT));
    }

    @Test
    public void testAKnnConditionIsLeftToTheFold() throws Exception {
        index(FIELDS + NAME, "'name':'a'");
        condition = __.start().has("name", Text.knn("{}"));
        AggregatePushdown pushdown = AggregatePushdown.of(context(columns(COUNT)),
                client.admin().indices().prepareGetMappings(INDEX).get().mappings().get(INDEX));
        assertFalse(pushdown.groups(10).isPresent());
    }

    @Test
    public void testAValueTheDocumentsMayWriteInAnotherWayIsLeftToTheFold() throws Exception {
        index(FIELDS + NAME, "'name':1.10", "'name':'1.1'", "'name':12", "'name':'12'", "'serial':9007199254740993,'weight':-0.0",
                "'serial':9007199254740992,'weight':0.0");
        assertEquals("[[1.1, 2], [12, 2], [null, 2]]", folded(key("name"), COUNT));
        assertEquals("[[9007199254740992, 1], [9007199254740993, 1], [null, 4]]", folded(key("serial"), COUNT));
        assertEquals("[[0.0, 2], [null, 4]]", folded(key("weight"), COUNT));
        condition = __.start().has("name", "12");
        assertEquals("[[12, 2]]", pushed(key("name"), COUNT));
    }

    @Test
    public void testTypesWithoutAProofIdsAndDistinctAreLeftToTheFold() throws Exception {
        index(FIELDS + NAME, "'height':0.1,'gender':1,'name':'a'", "'height':0.1,'gender':1,'name':'a'");
        assertEquals("[[0.1, 2]]", folded(key("height"), COUNT));
        assertEquals("[[1, 2]]", folded(key("gender"), COUNT));
        assertEquals("[[0, 1], [1, 1]]", folded(key("id"), COUNT));
        assertEquals("[[1]]", folded(new Column("n", Function.count, true, "d", "name")));
    }

    @Test
    public void testPastMaxGroupsTheFoldAnswersInPartOrRefuses() throws Exception {
        index(FIELDS + NAME, "'name':'a'", "'name':'b'", "'name':'c'", "'name':'a'");
        maxGroups = 2;
        TableQueryResult table = both(columns(key("name"), COUNT), false);
        assertEquals(2, table.getSize());
        assertEquals(BudgetBreach.MAX_GROUPS, table.getTruncated().getBudget());
        try {
            read(cursor(columns(key("name"), COUNT)), OnBreach.fail);
            fail("expected a refusal");
        } catch (BudgetExceededException e) {
            assertEquals(BudgetBreach.MAX_GROUPS, e.getBreach().getBudget());
        }
    }

    @Test
    public void testAnAggregationOpenSearchRefusesIsLeftToTheFold() throws Exception {
        index(FIELDS + NAME, "'name':'a'", "'name':'b'");
        limitBuckets("10");
        try {
            assertEquals("[[a, 1], [b, 1]]", folded(key("name"), COUNT));
        } finally {
            limitBuckets(null);
        }
    }

    private static void limitBuckets(String most) {
        client.admin().cluster().prepareUpdateSettings().setTransientSettings(Settings.builder().put("search.max_buckets", most).build()).get();
    }
    //endregion
}
