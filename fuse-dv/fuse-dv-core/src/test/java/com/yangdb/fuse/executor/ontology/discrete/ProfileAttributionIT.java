package com.yangdb.fuse.executor.ontology.discrete;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.driver.IdGeneratorDriver;
import com.yangdb.fuse.executor.ontology.schema.GraphElementSchemaProviderJsonFactory;
import com.yangdb.fuse.executor.ontology.schema.load.CSVTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils;
import com.yangdb.fuse.executor.ontology.schema.load.GraphDataLoader;
import com.yangdb.fuse.executor.ontology.schema.load.IndexProviderBasedCSVLoader;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.ProfilingClient;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.profile.QueryProfile;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.test.BaseITMarker;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversalSource;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.action.search.SearchType;
import org.unipop.configuration.UniGraphConfiguration;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.*;
import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;

/**
 * F3 (docs/revival/F3_PROFILE.md) on a real node: the M1 traversals of {@code (a:Person)-[:Own]->(b)} run with a
 * profile open, through {@link ProfilingClient} over a {@link CountingClient}. The profile counts what was sent, gives
 * each step what its searches returned, and the rows are the same as without it.
 */
public class ProfileAttributionIT implements BaseITMarker {
    private static final String OWN_HEADER = "id,entityA.id,entityA.type,entityA.firstName,entityA.name,entityB.id,entityB.type,entityB.name,startDate,endDate\n";

    private GraphTraversalSource g;
    private CountingClient counting;

    @Before
    public void setUp() throws Exception {
        DataLoaderUtils.init(client, nestedSchema);
        CSVTransformer transformer = new CSVTransformer(config, ontologyProvider, nestedProviderIfc, nestedSchema,
                Mockito.mock(IdGeneratorDriver.class), client);
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client, transformer, nestedSchema);
        load(loader, "Entity", "Person", "id,firstName,lastName,gender,birthDate,deathDate,height,name\n" +
                "42,p42,,male,,,,p42\n85,p85,,male,,,,p85\n");
        load(loader, "Entity", "Dragon", "id,name,birthDate,power,gender,color\n34,d34,,,,\n42,d42,,,,\n7,d7,,,,\n");
        load(loader, "Entity", "Horse", "id,name,weight,maxSpeed,distance\n7,h7,,,\n");
        load(loader, "Relation", "Own", OWN_HEADER +
                "own1,42,Person,p42,p42,34,Dragon,d34,01/01/1900,\n" +
                "own2,42,Person,p42,p42,7,Horse,h7,01/01/1900,\n" +
                "own4,85,Person,p85,p85,42,Dragon,d42,01/01/1900,\n" +
                "own5,85,Person,p85,p85,7,Dragon,d7,01/01/1900,\n");
        client.admin().indices().refresh(new RefreshRequest()).actionGet();

        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Cached(
                new GraphElementSchemaProviderJsonFactory(config, nestedProviderIfc, ontologyProvider).get(ontology));
        OpensearchGraphConfiguration graphConfiguration = new OpensearchGraphConfiguration();
        graphConfiguration.setElasticGraphDefaultSearchSize(1000);
        graphConfiguration.setElasticGraphMaxSearchSize(1000);
        graphConfiguration.setElasticGraphScrollSize(1000);
        graphConfiguration.setElasticGraphScrollTime(60000);
        UniGraphConfiguration uniGraphConfiguration = new UniGraphConfiguration();
        uniGraphConfiguration.setBulkMax(1000);
        uniGraphConfiguration.setBulkStart(1000);

        // the service's chain: the profiling client wraps the client that sends; the test double counts what is sent
        counting = new CountingClient(client);
        g = new M1ElasticUniGraphProvider(new ProfilingClient(counting), graphConfiguration, uniGraphConfiguration,
                ont -> schemaProvider, context -> SearchOrderProvider.of(SearchOrderProvider.EMPTY, SearchType.DEFAULT),
                new MetricRegistry()).getGraph(ontology).traversal();
    }

    private static void load(IndexProviderBasedCSVLoader loader, String kind, String label, String csv) throws Exception {
        LoadResponse<String, FuseError> response = loader.load(kind, label, csv, GraphDataLoader.Directive.INSERT);
        Assert.assertTrue(label + " load failures: " + response.getResponses().get(1).getFailures(),
                response.getResponses().get(1).getFailures().isEmpty());
    }

    /** the plan the traversals below follow: A, the relationship, B */
    private static PlanWithCost<Plan, PlanDetailedCost> plan(String relTag) {
        return new PlanWithCost<>(new Plan(
                new EntityOp(new AsgEBase<>(new ETyped(1, "A", "Person", 2))),
                new RelationOp(new AsgEBase<>(new Rel(2, "Own", Rel.Direction.R, relTag, 3))),
                new EntityOp(new AsgEBase<>(new ETyped(3, "B", "Dragon", 0)))), null);
    }

    /** the planner's shape for {@code (a:Person {id})-[:Own]->(b)} */
    private GraphTraversal<?, Path> outgoing(String personId) {
        return g.V().as("A")
                .has(CONSTRAINT, Constraint.by(__.and(__.has(T.id, personId), __.has(T.label, "Person"))))
                .outE().as("A-->B").has(CONSTRAINT, Constraint.by(__.has(T.label, "Own")))
                .otherV().as("B")
                .path();
    }

    /** with a filter on the target: its search runs in the promise-filter step before B */
    private GraphTraversal<?, Path> ownedDragons() {
        return g.V().as("A")
                .has(CONSTRAINT, Constraint.by(__.has(T.label, "Person")))
                .bothE().as("A--B").has(CONSTRAINT, Constraint.by(__.has(T.label, "Own")))
                .otherV()
                .outE(GlobalConstants.Labels.PROMISE_FILTER)
                .has(CONSTRAINT, Constraint.by(__.has(T.label, "Dragon")))
                .otherV().as("B")
                .path();
    }

    private static List<String> rows(List<Path> paths) {
        return paths.stream().map(p -> ((Element) p.get("A")).id() + "->" + ((Element) p.get("B")).id())
                .sorted().collect(Collectors.toList());
    }

    private QueryProfile profiled(Supplier<List<Path>> run, List<Path>[] rows, String relTag) {
        counting.requests.clear();
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        try {
            rows[0] = run.get();
        } finally {
            scope.close();
        }
        scope.attach("q", "1", "1", plan(relTag));
        return scope.toProfile();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testEachStepGetsWhatItsSearchesReturnedAndTheTotalIsWhatWasSent() {
        List<Path>[] rows = new List[1];
        QueryProfile profile = profiled(() -> outgoing("42").toList(), rows, null);

        Assert.assertEquals(counting.searches(), profile.getTotals().getRequests());
        Assert.assertTrue(profile.getTotals().getRequests() > 0);
        Assert.assertEquals(Collections.emptyMap(), profile.getUnattributed().getRequests());

        QueryProfile.Step a = profile.getSteps().get(0);
        Assert.assertEquals(Integer.valueOf(1), a.getRequests().get(ProfilingClient.SEARCH));
        Assert.assertEquals(1, a.getHits());
        Assert.assertEquals(1, a.getActual());
        QueryProfile.Step own = profile.getSteps().get(1);
        Assert.assertTrue(own.getRequests().toString(), own.getRequests().get(ProfilingClient.SEARCH) >= 1);
        Assert.assertEquals(2, own.getActual());
        Assert.assertTrue(own.getHits() >= own.getActual());
        Assert.assertEquals(rows[0].size(), own.getActual());
        Assert.assertTrue(profile.getSteps().get(2).getRequests().isEmpty());
        Assert.assertEquals(a.getHits() + own.getHits(), profile.getTotals().getHits());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testTheFilterSearchIsTheFilteredEntitysStep() {
        List<Path>[] rows = new List[1];
        QueryProfile profile = profiled(() -> ownedDragons().toList(), rows, "A--B");

        Assert.assertEquals(counting.searches(), profile.getTotals().getRequests());
        Assert.assertEquals(Collections.emptyMap(), profile.getUnattributed().getRequests());
        QueryProfile.Step b = profile.getSteps().get(2);
        Assert.assertTrue(b.getRequests().toString(), b.getRequests().get(ProfilingClient.SEARCH) >= 1);
        // three dragons are owned: 34, 42 and 7 (Horse 7 is not a dragon)
        Assert.assertEquals(3, b.getActual());
        Assert.assertEquals(3, rows[0].size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testTheRowsAreTheSameWithAndWithoutTheProfile() {
        counting.requests.clear();
        List<String> plain = rows(ownedDragons().toList());
        int sentWithout = counting.searches();
        List<Path>[] rows = new List[1];
        QueryProfile profile = profiled(() -> ownedDragons().toList(), rows, "A--B");
        Assert.assertEquals(plain, rows(rows[0]));
        Assert.assertEquals(sentWithout, profile.getTotals().getRequests());
        List<String> outgoingPlain = rows(outgoing("85").toList());
        profiled(() -> outgoing("85").toList(), rows, null);
        Assert.assertEquals(outgoingPlain, rows(rows[0]));
    }
}
