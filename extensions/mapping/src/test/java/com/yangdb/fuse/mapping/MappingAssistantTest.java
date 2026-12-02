package com.yangdb.fuse.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.ontology.schema.GraphElementSchemaProviderJsonFactory;
import com.yangdb.fuse.mapping.api.*;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.Relation;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.junit.Assert;
import org.junit.Test;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Golden tests (ROADMAP F32.6, started here): the suggestion for each reference dataset has the structure of its
 * hand-written mapping (examples/otel, examples/flights/event, the Dragons index provider). Names are compared only
 * where the rules can know them.
 */
public class MappingAssistantTest {
    private static Suggestion suggest(EvidenceSource source, String... indices) {
        Suggestion s = new DefaultMappingAssistant(MappingPlugins.installed(), source).suggest(new SuggestRequest(null, Arrays.asList(indices)));
        // whatever is suggested loads into the engine's schema, as registering it would
        GraphElementSchemaProvider schema = new GraphElementSchemaProviderJsonFactory(s.indexProvider, s.ontology).get(s.ontology);
        Assert.assertNotNull(schema);
        return s;
    }

    private static Entity entity(Suggestion s, String type) {
        return s.indexProvider.getEntity(type).orElseThrow(() -> new AssertionError("no entity " + type + " in " + types(s)));
    }

    private static Relation relationByField(Suggestion s, String field) {
        return s.indexProvider.getRelations().stream().filter(r -> field.equals(r.getAdditionalProperties().get("targetIdField")))
                .findFirst().orElseThrow(() -> new AssertionError("no relationship by " + field));
    }

    /** every relationship by a field, as name:pairs */
    private static List<String> relationsByField(Suggestion s, String field) {
        return s.indexProvider.getRelations().stream().filter(r -> field.equals(r.getAdditionalProperties().get("targetIdField")))
                .map(r -> r.getType() + ":" + String.join(",", pairs(s, r.getType()))).sorted().collect(Collectors.toList());
    }

    private static List<String> types(Suggestion s) {
        return s.indexProvider.getEntities().stream().map(Entity::getType).collect(Collectors.toList());
    }

    private static List<String> pairs(Suggestion s, String relation) {
        return s.ontology.getRelationshipTypes().stream().filter(r -> r.getrType().equals(relation))
                .flatMap(r -> r.getePairs().stream()).map(p -> p.geteTypeA() + "->" + p.geteTypeB()).sorted().collect(Collectors.toList());
    }

    private static List<String> properties(Suggestion s, String type) {
        return s.ontology.getEntityTypes().stream().filter(e -> e.geteType().equals(type)).findFirst().get().getProperties();
    }

    // ---------------------------------------------------------------- OpenTelemetry spans

    @Test
    public void otelSpans() throws Exception {
        Suggestion s = suggest(Samples.otel(), "otel_spans");
        Entity span = entity(s, "Span");
        Assert.assertEquals("Event", span.getMapping());
        Assert.assertEquals("spanId", span.getAdditionalProperties().get("idField"));
        Assert.assertEquals(Collections.singletonList("otel_spans"), span.getProps().getValues());

        Relation parent = relationByField(s, "parentSpanId");
        Assert.assertEquals("Field", parent.getMapping());
        Assert.assertEquals(Collections.singletonList("Span->Span"), pairs(s, parent.getType()));

        Assert.assertEquals("Derived", entity(s, "Service").getMapping());
        Assert.assertEquals(Collections.singletonList("Span->Service"), pairs(s, relationByField(s, "serviceName").getType()));
        Assert.assertEquals("Derived", entity(s, "Trace").getMapping());
        Assert.assertTrue(properties(s, "Trace").contains("traceGroup"));
        Relation in = relationByField(s, "traceId");
        Assert.assertEquals("traceGroup", in.getRedundant().get(0).getRedundantName());

        // kind repeats but nothing says it is a thing: a property, offered as an entity
        Assert.assertFalse(types(s).contains("Kind"));
        Assert.assertTrue(properties(s, "Span").contains("kind"));
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Span.kind")));
        // the span's label stays a property
        Assert.assertTrue(properties(s, "Span").contains("name"));
    }

    // ---------------------------------------------------------------- flights, the sample index as it is

    @Test
    public void flightsInPlace() throws Exception {
        Suggestion s = suggest(Samples.flights(), "opensearch_dashboards_sample_data_flights");
        Entity flight = entity(s, "Flight");
        Assert.assertEquals("Event", flight.getMapping());
        Assert.assertEquals("FlightNum", flight.getAdditionalProperties().get("idField"));

        Entity airport = entity(s, "Airport");
        Assert.assertEquals("Derived", airport.getMapping());
        Assert.assertEquals(Collections.singletonList("Flight->Airport"), pairs(s, relationByField(s, "OriginAirportID").getType()));
        Assert.assertEquals(Collections.singletonList("Flight->Airport"), pairs(s, relationByField(s, "DestAirportID").getType()));
        Assert.assertEquals("OriginAirport", relationByField(s, "OriginAirportID").getType());
        // the airport's properties come from the matching side's fields
        List<String> props = properties(s, "Airport");
        Assert.assertTrue(props.toString(), props.containsAll(Arrays.asList("name", "cityName", "country")));
        Map<String, String> origin = relationByField(s, "OriginAirportID").getRedundant().stream()
                .collect(Collectors.toMap(r -> r.getName(), r -> r.getRedundantName()));
        Assert.assertEquals("OriginCityName", origin.get("cityName"));
        Assert.assertEquals("Origin", origin.get("name"));
        Map<String, String> dest = relationByField(s, "DestAirportID").getRedundant().stream()
                .collect(Collectors.toMap(r -> r.getName(), r -> r.getRedundantName()));
        Assert.assertEquals("DestCityName", dest.get("cityName"));
        // and are not the flight's
        Assert.assertFalse(properties(s, "Flight").contains("OriginCityName"));
        Assert.assertTrue(properties(s, "Flight").contains("OriginAirportID"));

        // Carrier: four repeating values that determine nothing. Statistics can't tell it from the weather: offered
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Flight.Carrier")));
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Flight.OriginWeather")));
        // FlightDelayType determines only the yes/no FlightDelay: not evidence of an entity
        Assert.assertFalse(types(s).contains("FlightDelayType"));
    }

    // ---------------------------------------------------------------- Dragons, YANG-DB's own layout

    @Test
    public void dragonsLayout() {
        Suggestion s = suggest(Samples.dragons(), "person", "dragon", "own", "know", "idx_fire_*");
        Assert.assertEquals("Index", entity(s, "Person").getMapping());
        Assert.assertEquals("Index", entity(s, "Dragon").getMapping());
        Assert.assertEquals(Collections.singletonList("dragon"), entity(s, "Dragon").getProps().getValues());

        // Profession: a nested entity of Person
        Entity profession = entity(s, "Profession");
        Assert.assertEquals("nested", profession.getPartition());
        Assert.assertEquals(Collections.singletonList("Profession"),
                entity(s, "Person").getNested().stream().map(Entity::getType).collect(Collectors.toList()));
        Assert.assertEquals(Collections.singletonList("Person->Profession"), pairs(s, "HasProfession"));

        Assert.assertEquals(Collections.singletonList("Person->Dragon"), pairs(s, "Own"));
        Relation own = s.indexProvider.getRelation("Own").get();
        Assert.assertEquals(Collections.singletonList("own"), own.getProps().getValues());
        Map<String, List<String>> redundantSides = own.getRedundant().stream()
                .collect(Collectors.toMap(com.yangdb.fuse.model.schema.Redundant::getName, com.yangdb.fuse.model.schema.Redundant::getSide));
        Assert.assertEquals("name.keyword is name's multi-field, not a field of its own",
                new java.util.HashSet<>(Arrays.asList("name", "firstName")), redundantSides.keySet());
        Assert.assertEquals(Arrays.asList("entityA", "entityB"), redundantSides.get("name"));
        // the sides are the out documents': firstName is the person's (entityA), though the in copies hold it under
        // entityB (Q32)
        Assert.assertEquals(Collections.singletonList("entityA"), redundantSides.get("firstName"));
        Assert.assertTrue(s.indexProvider.getRelation("Know").get().isSymmetric());
        Assert.assertFalse(own.isSymmetric());

        // Fire: split by year into idx_fire_500 (empty), idx_fire_1000, idx_fire_1500
        Relation fire = s.indexProvider.getRelation("Fire").get();
        Assert.assertEquals("time", fire.getPartition());
        Assert.assertEquals(Arrays.asList("500", "1000", "1500"), fire.getProps().getValues());
        Assert.assertEquals("date", fire.getProps().getPartitionField());
        Assert.assertEquals("idx_fire_%s", fire.getProps().getIndexFormat());
        Assert.assertEquals(Collections.singletonList("Dragon->Dragon"), pairs(s, "Fire"));
        Assert.assertTrue(fire.isSymmetric());
        Assert.assertEquals("color", fire.getRedundant().get(0).getName());
    }

    // ---------------------------------------------------------------- several indices: spans and logs

    @Test
    public void spansAndLogs() throws Exception {
        Suggestion s = suggest(Samples.otelWithLogs(), "otel_*");
        Assert.assertEquals(Arrays.asList("otel_logs", "otel_spans"), s.indices);
        Entity log = entity(s, "Log");
        Assert.assertEquals("logId", log.getAdditionalProperties().get("idField"));
        // the cross-index link: a log's spanId is a span id
        Relation logSpan = relationByField(s, "spanId");
        Assert.assertEquals(Collections.singletonList("Log->Span"), pairs(s, logSpan.getType()));
        Assert.assertEquals(Collections.singletonList("otel_logs"), logSpan.getProps().getValues());
        // one Service and one Trace across both indices
        Assert.assertEquals(1, types(s).stream().filter(t -> t.startsWith("Service")).count());
        // one relationship type for both sources (KNOWN_ISSUES Q25), over both indices: each pair reads its source's
        Assert.assertEquals(Collections.singletonList("HasService:Log->Service,Span->Service"), relationsByField(s, "serviceName"));
        Assert.assertEquals(Arrays.asList("otel_logs", "otel_spans"),
                s.indexProvider.getRelation("HasService").get().getProps().getValues().stream().sorted().collect(Collectors.toList()));
        // spans carry the trace's traceGroup, logs don't: one type each, so no Trace reached from a log lacks it
        Assert.assertEquals(Arrays.asList("LogHasTrace:Log->Trace", "SpanHasTrace:Span->Trace"), relationsByField(s, "traceId"));
        Assert.assertEquals(Collections.singletonList("otel_spans"), s.indexProvider.getRelation("SpanHasTrace").get().getProps().getValues());
        // the body is a label: never an entity
        Assert.assertFalse(types(s).contains("Body"));
    }

    // ---------------------------------------------------------------- normalized indices, with an array of ids

    @Test
    public void normalizedIndicesWithAnArray() {
        Suggestion s = suggest(Samples.shop(), "shop_*");
        Assert.assertEquals(Arrays.asList("Customer", "Order", "Product"), types(s).stream().sorted().collect(Collectors.toList()));
        Assert.assertEquals("customerId", entity(s, "Customer").getAdditionalProperties().get("idField"));
        Assert.assertEquals("orderId", entity(s, "Order").getAdditionalProperties().get("idField"));
        // a key field into another index, and an array of them
        Assert.assertEquals(Collections.singletonList("Order->Customer"), pairs(s, relationByField(s, "customerId").getType()));
        Relation items = relationByField(s, "productIds");
        Assert.assertEquals(Collections.singletonList("Order->Product"), pairs(s, items.getType()));
        Assert.assertEquals(Collections.singletonList("shop_orders"), items.getProps().getValues());
        // the categories and countries repeat, but nothing says they are things: choices, kept properties
        Assert.assertTrue(properties(s, "Product").contains("category"));
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Product.category") && a.chosen.equals("property")));
    }

    // ---------------------------------------------------------------- dynamic mappings: text with a keyword sub-field

    @Test
    public void dynamicMappings() {
        Suggestion s = suggest(Samples.dynamic(), "dyn_*");
        // the ids and links are the keyword sub-fields (exact); the id-like name wins over another unique field
        Assert.assertEquals("userId.keyword", entity(s, "User").getAdditionalProperties().get("idField"));
        Assert.assertEquals("eventId.keyword", entity(s, "Event").getAdditionalProperties().get("idField"));
        Relation user = relationByField(s, "userId.keyword");
        Assert.assertEquals(Collections.singletonList("Event->User"), pairs(s, user.getType()));
        // properties are named after the text field, typed text: the engine reads name and matches name.keyword
        Assert.assertTrue(properties(s, "User").containsAll(Arrays.asList("name", "plan")));
        Assert.assertTrue(properties(s, "User").stream().noneMatch(p -> p.contains("keyword")));
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Event.action")));
        Assert.assertEquals("text", s.ontology.getProperties().stream().filter(p -> p.getpType().equals("plan")).findFirst().get().getType());
    }

    // ---------------------------------------------------------------- the output

    @Test
    public void everyElementHasItsEvidence() throws Exception {
        Suggestion s = suggest(Samples.otel(), "otel_spans");
        for (Entity e : s.indexProvider.getEntities()) {
            Assert.assertTrue(e.getType(), s.evidence.stream().anyMatch(x -> x.element.equals("entity:" + e.getType())));
        }
        for (Relation r : s.indexProvider.getRelations()) {
            Assert.assertTrue(r.getType(), s.evidence.stream().anyMatch(x -> x.element.equals("relation:" + r.getType())));
        }
        Assert.assertTrue(s.evidence.stream().allMatch(x -> x.rule != null && !x.rule.isEmpty() && x.confidence != null));
    }

    @Test
    public void theSuggestionIsJsonTheCatalogTakes() throws Exception {
        Suggestion s = suggest(Samples.otel(), "otel_spans");
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(s);
        Map<?, ?> back = mapper.readValue(json, Map.class);
        Assert.assertEquals("1", back.get("specVersion"));
        // the two documents round-trip as the catalog routes read them
        Ontology o = mapper.readValue(mapper.writeValueAsString(back.get("ontology")), Ontology.class);
        IndexProvider p = mapper.readValue(mapper.writeValueAsString(back.get("indexProvider")), IndexProvider.class);
        Assert.assertEquals(s.ontology.getOnt(), o.getOnt());
        Assert.assertEquals("spanId", p.getEntity("Span").get().getAdditionalProperties().get("idField"));
        Assert.assertEquals("SpanGraph", o.getOnt());
    }

    @Test
    public void theOntologyNameIsTheRequests() throws Exception {
        Suggestion s = new DefaultMappingAssistant(MappingPlugins.installed(), Samples.otel())
                .suggest(new SuggestRequest("Traces", Collections.singletonList("otel_spans")));
        Assert.assertEquals("Traces", s.ontology.getOnt());
        Assert.assertEquals("Traces", s.indexProvider.getOntology());
    }

    @Test(expected = IllegalArgumentException.class)
    public void noIndexMatches() throws Exception {
        new DefaultMappingAssistant(MappingPlugins.installed(), Samples.otel()).suggest(new SuggestRequest(null, Collections.singletonList("nothing_*")));
    }
}
