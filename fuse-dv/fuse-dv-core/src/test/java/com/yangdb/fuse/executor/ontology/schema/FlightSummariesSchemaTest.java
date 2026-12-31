package com.yangdb.fuse.executor.ontology.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.Optional;

/**
 * ROADMAP F51.3: entities an OpenSearch transform keeps as indices (examples/flights/materialized), mapped with the
 * kinds any existing index uses.
 */
public class FlightSummariesSchemaTest {
    private static GraphElementSchemaProvider schema;

    @BeforeClass
    public static void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        File dir = new File("../../examples/flights/materialized");
        Ontology ontology = mapper.readValue(new File(dir, "FlightSummaries.json"), Ontology.class);
        IndexProvider provider = mapper.readValue(new File(dir, "FlightSummaries-indexProvider.json"), IndexProvider.class);
        schema = new GraphElementSchemaProviderJsonFactory(IndexProviderRules.validate(provider, "0.12.0"), ontology).get(ontology);
    }

    @Test
    public void testEachMaterializedEntityIsKeyedByAFieldOfItsIndex() {
        Assert.assertEquals(Optional.of("carrier"), Iterables.getOnlyElement(schema.getVertexSchemas("Carrier")).getIdField());
        Assert.assertEquals(Optional.of("shiftId"), Iterables.getOnlyElement(schema.getVertexSchemas("Shift")).getIdField());
        Assert.assertEquals(Optional.of("routeId"), Iterables.getOnlyElement(schema.getVertexSchemas("Route")).getIdField());
        Assert.assertEquals(Collections.singletonList("flight_shifts"), Lists.newArrayList(
                Iterables.getOnlyElement(schema.getVertexSchemas("Shift")).getIndexPartitions().get().getIndices()));
    }

    @Test
    public void testFlightsReachTheirMaterializedCarrierInBothDirections() {
        GraphEdgeSchema out = Iterables.getOnlyElement(schema.getEdgeSchemas("Flight", Direction.OUT, "OperatedBy"));
        Assert.assertEquals(Collections.singletonList("Carrier"), Lists.newArrayList(out.getEndB().get().getIdFields()));
        Assert.assertEquals(Optional.of("Carrier"), out.getEndB().get().getLabel());
        GraphEdgeSchema in = Iterables.getOnlyElement(schema.getEdgeSchemas("Carrier", Direction.IN, "OperatedBy"));
        Assert.assertEquals(Collections.singletonList("FlightNum"), Lists.newArrayList(in.getEndB().get().getIdFields()));
    }

    @Test
    public void testARouteHoldsBothOfItsAirports() {
        GraphEdgeSchema from = Iterables.getOnlyElement(schema.getEdgeSchemas("Route", Direction.OUT, "RouteFrom"));
        GraphEdgeSchema to = Iterables.getOnlyElement(schema.getEdgeSchemas("Route", Direction.OUT, "RouteTo"));
        Assert.assertEquals(Collections.singletonList("routeId"), Lists.newArrayList(from.getEndA().get().getIdFields()));
        Assert.assertEquals(Collections.singletonList("origin"), Lists.newArrayList(from.getEndB().get().getIdFields()));
        Assert.assertEquals(Collections.singletonList("dest"), Lists.newArrayList(to.getEndB().get().getIdFields()));
        Assert.assertTrue("airports have no index of their own", Iterables.isEmpty(schema.getVertexSchemas("Airport")));
    }
}
