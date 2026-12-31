package com.yangdb.fuse.executor.ontology.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch;
import com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * ROADMAP F51.1: the schema a Filter entity generates. {@code CancelledFlight} of {@code Flight} on the event index
 * (examples/flights/event) and {@code BlackDragon} of {@code Dragon} in the loader layout (the Dragons assembly).
 */
public class FilterEntitySchemaTest {
    private static final ObjectMapper mapper = new ObjectMapper();

    private static ObjectNode read(String path) throws Exception {
        return (ObjectNode) mapper.readTree(new File(path));
    }

    private static ObjectNode filter(String type, String of, String field, Object value) {
        ObjectNode entity = mapper.createObjectNode();
        entity.put("type", type);
        entity.put("mapping", "Filter");
        entity.put("of", of);
        ObjectNode term = mapper.createObjectNode();
        term.putPOJO(field, value);
        entity.set("query", mapper.createObjectNode().set("term", term));
        return entity;
    }

    private static void addEntityType(ObjectNode ontology, String type, String... properties) {
        ObjectNode entityType = mapper.createObjectNode();
        entityType.put("eType", type);
        entityType.put("name", type);
        entityType.set("metadata", mapper.createArrayNode().add("id").add("type"));
        ArrayNode props = mapper.createArrayNode();
        for (String p : properties) {
            props.add(p);
        }
        entityType.set("properties", props);
        ((ArrayNode) ontology.get("entityTypes")).add(entityType);
    }

    private static void addPair(ObjectNode ontology, String relation, String a, String b) {
        for (com.fasterxml.jackson.databind.JsonNode r : ontology.get("relationshipTypes")) {
            if (r.get("rType").asText().equals(relation)) {
                ObjectNode pair = mapper.createObjectNode();
                pair.put("eTypeA", a);
                pair.put("eTypeB", b);
                ((ArrayNode) r.get("ePairs")).add(pair);
            }
        }
    }

    private static GraphElementSchemaProvider schema(ObjectNode ontology, ObjectNode provider) throws Exception {
        Ontology o = mapper.treeToValue(ontology, Ontology.class);
        IndexProvider p = mapper.treeToValue(provider, IndexProvider.class);
        // as the engine builds it: the provider's schema seen through the ontology (OntologySchemaProvider)
        return new com.yangdb.fuse.executor.ontology.OntologyGraphElementSchemaProviderFactory(
                ontology1 -> new GraphElementSchemaProviderJsonFactory(p, ontology1).get(ontology1)).get(o);
    }

    private static ObjectNode flightsOntology() throws Exception {
        ObjectNode ontology = read("../../examples/flights/event/FlightEvents.json");
        addEntityType(ontology, "CancelledFlight", "flightNum", "price", "cancelled");
        addPair(ontology, "DepartsFrom", "CancelledFlight", "Airport");
        return ontology;
    }

    private static ObjectNode flightsProvider() throws Exception {
        ObjectNode provider = read("../../examples/flights/event/FlightEvents-indexProvider.json");
        ((ArrayNode) provider.get("entities")).add(filter("CancelledFlight", "Flight", "Cancelled", true));
        return provider;
    }

    private static GraphElementSchemaProvider flights() throws Exception {
        return schema(flightsOntology(), flightsProvider());
    }

    private static GraphElementSchemaProvider dragons() throws Exception {
        String dir = "../../distribution/resources/assembly/Dragons/";
        ObjectNode ontology = read(dir + "ontology/Dragons.json");
        addEntityType(ontology, "BlackDragon", "name", "color");
        addPair(ontology, "Own", "Person", "BlackDragon");
        ObjectNode provider = read(dir + "indexProvider/DragonsIndexProvider.conf");
        ((ArrayNode) provider.get("entities")).add(filter("BlackDragon", "Dragon", "color", "BLACK"));
        return schema(ontology, provider);
    }

    @Test
    public void testFilterEntityIsAFilterVertexSchemaOnItsBaseIndex() throws Exception {
        GraphElementSchemaProvider schema = flights();
        GraphVertexSchema cancelled = Iterables.getOnlyElement(schema.getVertexSchemas("CancelledFlight"));
        Assert.assertTrue(cancelled instanceof FilterVertexSchema);
        Assert.assertEquals(Optional.of("Flight"), cancelled.getFilterOf());
        Assert.assertEquals(Collections.singletonList("opensearch_dashboards_sample_data_flights"),
                Lists.newArrayList(cancelled.getIndexPartitions().get().getIndices()));
        Assert.assertEquals(Optional.of("FlightNum"), cancelled.getIdField());
        // only the properties the ontology lists for the Filter entity, read from the base's fields
        Assert.assertTrue(cancelled.getProperty("price").isPresent());
        Assert.assertFalse(cancelled.getProperty("delayType").isPresent());
    }

    @Test
    public void testTheBaseSchemaIsUnchangedByItsFilterEntity() throws Exception {
        String dir = "../../examples/flights/event/";
        ObjectNode plainOntology = read(dir + "FlightEvents.json");
        GraphElementSchemaProvider plain = schema(plainOntology, read(dir + "FlightEvents-indexProvider.json"));
        GraphElementSchemaProvider withFilter = flights();
        GraphVertexSchema before = Iterables.getOnlyElement(plain.getVertexSchemas("Flight"));
        GraphVertexSchema after = Iterables.getOnlyElement(withFilter.getVertexSchemas("Flight"));
        Assert.assertFalse(after instanceof FilterVertexSchema);
        Assert.assertEquals(Optional.empty(), after.getFilterOf());
        Assert.assertEquals(before.getIdField(), after.getIdField());
        Assert.assertEquals(Lists.newArrayList(before.getIndexPartitions().get().getIndices()),
                Lists.newArrayList(after.getIndexPartitions().get().getIndices()));
        Assert.assertEquals(Iterables.size(before.getProperties()), Iterables.size(after.getProperties()));
        Assert.assertEquals(before.getConstraint().getTraversalConstraint().toString(), after.getConstraint().getTraversalConstraint().toString());
        // the base's edges, read from the base's side, are the same
        Assert.assertEquals(Iterables.size(plain.getEdgeSchemas("Flight", Direction.OUT, "DepartsFrom")),
                Iterables.size(withFilter.getEdgeSchemas("Flight", Direction.OUT, "DepartsFrom")));
    }

    @Test
    public void testFieldRelationshipIsReadFromTheFilterSourceOnly() throws Exception {
        GraphElementSchemaProvider schema = flights();
        GraphEdgeSchema out = Iterables.getOnlyElement(schema.getEdgeSchemas("CancelledFlight", Direction.OUT, "DepartsFrom"));
        Assert.assertEquals("CancelledFlight", out.getEndA().get().getLabel().get());
        Assert.assertEquals("Airport", out.getEndB().get().getLabel().get());
        Assert.assertEquals(Collections.singletonList("OriginAirportID"), Lists.newArrayList(out.getEndB().get().getIdFields()));
        // the airport's side keeps the base pair only: a hop into CancelledFlight is checked at the far end
        GraphEdgeSchema in = Iterables.getOnlyElement(schema.getEdgeSchemas("Airport", Direction.IN, "DepartsFrom"));
        Assert.assertEquals("Flight", in.getEndB().get().getLabel().get());
    }

    /** the relationships a query starting at the entity aggregates, as "relationship from source" */
    private static List<String> sources(GraphElementSchemaProvider schema, String derived) {
        return DerivedVertexSearch.sources(schema, derived).stream()
                .map(s -> s.getLabel() + " from " + s.getEndA().get().getLabel().get())
                .collect(Collectors.toList());
    }

    /** KNOWN_ISSUES Q89: the Filter entity's own pair is the base's documents again */
    @Test
    public void testAFilterEntityAddsNoSourceToADerivedEntity() throws Exception {
        String dir = "../../examples/flights/event/";
        GraphElementSchemaProvider plain = schema(read(dir + "FlightEvents.json"), read(dir + "FlightEvents-indexProvider.json"));
        List<String> expected = Arrays.asList("DepartsFrom from Flight", "ArrivesAt from Flight");
        Assert.assertEquals(expected, sources(plain, "Airport"));

        ObjectNode ontology = flightsOntology();
        addPair(ontology, "ArrivesAt", "CancelledFlight", "Airport");
        GraphElementSchemaProvider withFilter = schema(ontology, flightsProvider());
        Assert.assertEquals(expected, sources(withFilter, "Airport"));
        Assert.assertTrue(DerivedVertexSearch.isDerived(withFilter, "Airport"));
    }

    /** two real source types on the same index and field (Log and Span to Service) are both read */
    @Test
    public void testEachStoredSourceEntityOfADerivedEntityIsASource() throws Exception {
        ObjectNode ontology = flightsOntology();
        addEntityType(ontology, "Booking", "price");
        addPair(ontology, "DepartsFrom", "Booking", "Airport");
        ObjectNode provider = flightsProvider();
        ObjectNode booking = null;
        for (com.fasterxml.jackson.databind.JsonNode entity : provider.get("entities")) {
            if (entity.get("type").asText().equals("Flight")) {
                booking = entity.deepCopy();
            }
        }
        booking.put("type", "Booking");
        ((ArrayNode) provider.get("entities")).add(booking);
        Assert.assertEquals(Arrays.asList("DepartsFrom from Flight", "DepartsFrom from Booking", "ArrivesAt from Flight"),
                sources(schema(ontology, provider), "Airport"));
    }

    @Test
    public void testLoaderLayoutPairIsReadFromTheFilterSideWithTheStoredBaseType() throws Exception {
        GraphElementSchemaProvider schema = dragons();
        GraphVertexSchema black = Iterables.getOnlyElement(schema.getVertexSchemas("BlackDragon"));
        Assert.assertEquals(Optional.of("Dragon"), black.getFilterOf());
        Assert.assertEquals(Collections.singletonList("dragon"), Lists.newArrayList(black.getIndexPartitions().get().getIndices()));

        GraphEdgeSchema in = Iterables.getOnlyElement(schema.getEdgeSchemas("BlackDragon", Direction.IN, "Own"));
        Assert.assertEquals(Optional.of("BlackDragon"), in.getEndA().get().getLabel());
        Assert.assertEquals(Optional.of("Dragon"), in.getEndA().get().getStoredType());
        Assert.assertEquals(Optional.of("Person"), in.getEndB().get().getLabel());
        Assert.assertEquals(Optional.of("Person"), in.getEndB().get().getStoredType());

        // from the Person side, Own ends in Dragon (or Horse): no edge schema ends in the Filter entity
        List<GraphEdgeSchema> fromPerson = Lists.newArrayList(schema.getEdgeSchemas("Person", Direction.OUT, "Own"));
        Assert.assertFalse(fromPerson.isEmpty());
        Assert.assertTrue(fromPerson.stream().noneMatch(e -> e.getEndB().get().getLabel().equals(Optional.of("BlackDragon"))));
        // the base's pair is unchanged
        GraphEdgeSchema dragonIn = Iterables.getOnlyElement(schema.getEdgeSchemas("Dragon", Direction.IN, "Own"));
        Assert.assertEquals(Optional.of("Dragon"), dragonIn.getEndA().get().getStoredType());
    }

    /**
     * the engine reads a document of the base by its stored type as the base, never as its Filter entity (e2e:
     * MATCH (d:Dragon) answered BlackDragon when the ontology view dropped the Filter schema's base)
     */
    @Test
    public void testTheBaseTypeResolvesToTheBaseThroughTheOntologyView() throws Exception {
        GraphElementSchemaProvider schema = dragons();
        com.yangdb.fuse.unipop.controller.discrete.converter.VertexSchemaLabels labels =
                new com.yangdb.fuse.unipop.controller.discrete.converter.VertexSchemaLabels(schema, name -> java.util.Collections.emptySet());
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "dragon").get().getLabel());
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "dragon", Collections.singleton("Dragon")).get().getLabel());
        Assert.assertEquals("BlackDragon", labels.schemaOf("Dragon", "dragon", Collections.singleton("BlackDragon")).get().getLabel());
        GraphVertexSchema black = Iterables.getOnlyElement(schema.getVertexSchemas("BlackDragon"));
        Assert.assertTrue(black instanceof FilterVertexSchema);
        Assert.assertNotNull(((FilterVertexSchema) black).getQuery());
    }

    @Test
    public void testFilterEntityPropertiesMustBeItsBaseProperties() throws Exception {
        ObjectNode ontology = flightsOntology();
        addEntityType(ontology, "OddFlight", "price", "wingspan");
        ObjectNode provider = flightsProvider();
        ((ArrayNode) provider.get("entities")).add(filter("OddFlight", "Flight", "Cancelled", true));
        try {
            schema(ontology, provider);
            Assert.fail("a property its base does not have was accepted");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("wingspan"));
        }
    }

    @Test
    public void testFilterEntityPairNeedsItsBasePair() throws Exception {
        ObjectNode ontology = flightsOntology();
        addPair(ontology, "OperatedBy", "Airport", "CancelledFlight");
        try {
            schema(ontology, flightsProvider());
            Assert.fail("a Filter entity pair without its base pair was accepted");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("(Airport)->(Flight)"));
        }
    }

    /** a loader writes the base's documents: loading under a Filter entity's type is refused, the base is loadable */
    @Test
    public void testLoadingAFilterEntityIsRefused() throws Exception {
        IndexProvider provider = mapper.treeToValue(flightsProvider(), IndexProvider.class);
        try {
            EventMappings.loadable(provider.getEntity("CancelledFlight").get());
            Assert.fail("loading a Filter entity was accepted");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("load its documents as Flight"));
        }
        Assert.assertEquals("Flight", EventMappings.loadable(provider.getEntity("Flight").get()).getType());
    }
}
