package com.yangdb.fuse.executor.ontology.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Iterables;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.util.Collections;

/**
 * F21.2-F21.3: the index-provider mapping kinds Event / Derived / Field generate the schema the F21.0 spike built by
 * hand (FlightsEventIndexTraversalTest), from examples/flights/event.
 */
public class EventMappingsSchemaTest {
    private static GraphElementSchemaProvider schema;

    @BeforeClass
    public static void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        File dir = new File("../../examples/flights/event");
        Ontology ontology = mapper.readValue(new File(dir, "FlightEvents.json"), Ontology.class);
        IndexProvider provider = mapper.readValue(new File(dir, "FlightEvents-indexProvider.json"), IndexProvider.class);
        schema = new GraphElementSchemaProviderJsonFactory(provider, ontology).get(ontology);
    }

    @Test
    public void eventEntityIsAVertexOfTheExistingIndex() {
        Assert.assertEquals(1, Iterables.size(schema.getVertexSchemas("Flight")));
        Assert.assertEquals(Collections.singletonList("opensearch_dashboards_sample_data_flights"),
                com.google.common.collect.Lists.newArrayList(schema.getVertexSchemas("Flight").iterator().next().getIndexPartitions().get().getIndices()));
    }

    @Test
    public void eventEntityIdAndRenamedProperties() {
        com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema flight = schema.getVertexSchemas("Flight").iterator().next();
        Assert.assertEquals(java.util.Optional.of("FlightNum"), flight.getIdField());
        com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema price = flight.getProperty("price").get();
        Assert.assertEquals("AvgTicketPrice", com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema.fieldOf(price));
        Assert.assertEquals("AvgTicketPrice", price.getIndexingSchema(
                com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema.IndexingSchema.Type.exact).get().getName());
        // the reshaped Flights ontology's names, each read from its field in the sample
        Assert.assertEquals("FlightDelayType", com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema.fieldOf(flight.getProperty("delayType").get()));
        Assert.assertEquals("dayOfWeek", com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema.fieldOf(flight.getProperty("dayOfWeek").get()));
    }

    @Test
    public void derivedEntitiesHaveNoVertexSchema() {
        Assert.assertTrue(Iterables.isEmpty(schema.getVertexSchemas("Airport")));
        Assert.assertTrue(Iterables.isEmpty(schema.getVertexSchemas("Carrier")));
    }

    @Test
    public void fieldRelationshipFromTheDocument() {
        GraphEdgeSchema out = Iterables.getOnlyElement(schema.getEdgeSchemas("Flight", Direction.OUT, "DepartsFrom"));
        // the flight's id is its idField (FlightNum), not the document _id
        Assert.assertEquals(Collections.singletonList("FlightNum"), com.google.common.collect.Lists.newArrayList(out.getEndA().get().getIdFields()));
        Assert.assertEquals(Collections.singletonList("OriginAirportID"), com.google.common.collect.Lists.newArrayList(out.getEndB().get().getIdFields()));
        Assert.assertEquals("Airport", out.getEndB().get().getLabel().get());
        Assert.assertFalse("stored once: no direction field", out.getDirectionSchema().isPresent());
        // name, city, country, region and location of the airport, from the Origin* fields
        Assert.assertEquals(5, Iterables.size(out.getEndB().get().getRedundantProperties()));
    }

    @Test
    public void fieldRelationshipFromTheTarget() {
        // the same document read from the airport's side: ends swapped, direction reversed (Application endB)
        GraphEdgeSchema in = Iterables.getOnlyElement(schema.getEdgeSchemas("Airport", Direction.IN, "DepartsFrom"));
        Assert.assertEquals(Collections.singletonList("OriginAirportID"), com.google.common.collect.Lists.newArrayList(in.getEndA().get().getIdFields()));
        Assert.assertEquals("Flight", in.getEndB().get().getLabel().get());
        Assert.assertEquals(1, Iterables.size(schema.getEdgeSchemas("Carrier", Direction.IN, "OperatedBy")));
    }
}
