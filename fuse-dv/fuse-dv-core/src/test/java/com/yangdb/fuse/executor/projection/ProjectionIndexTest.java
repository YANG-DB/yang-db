package com.yangdb.fuse.executor.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.opensearch.ElasticIndexProviderMappingFactory;
import com.yangdb.fuse.model.ontology.Ontology;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.Map;
import java.util.TreeSet;

import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.QUERY_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.ROW_ID;

/** ROADMAP F22.3: one saved-results index per ontology, mapped from that ontology. */
public class ProjectionIndexTest {

    private static Ontology ontology(String path) throws Exception {
        return new ObjectMapper().readValue(new File(path), Ontology.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> node, String... path) {
        Map<String, Object> at = (Map<String, Object>) node.get("properties");
        for (String p : path) {
            Map<String, Object> next = (Map<String, Object>) at.get(p);
            Assert.assertNotNull("no mapping for " + p, next);
            Assert.assertEquals(p + " is nested", "nested", next.get("type"));
            at = (Map<String, Object>) next.get("properties");
        }
        return at;
    }

    @Test
    public void theIndexIsNamedAfterTheOntology() {
        Assert.assertEquals("projection_dragons", ProjectionIndex.name("Dragons"));
        Assert.assertEquals("projection_flightevents", ProjectionIndex.name("FlightEvents"));
        Assert.assertEquals("projection_my_graph_v2", ProjectionIndex.name("My Graph:v2"));
        Assert.assertTrue(ProjectionIndex.name("Dragons").startsWith(ProjectionIndex.LEGACY));
    }

    /** an ontology mapped onto event indices: Derived entities (Airport, Carrier) get a nested array like any type */
    @Test
    public void everyTypeOfAnEventOntologyIsNested() throws Exception {
        Map<String, Object> mapping = ElasticIndexProviderMappingFactory.projectionMapping(ontology("../../examples/flights/event/FlightEvents.json"));
        Map<String, Object> root = properties(mapping);
        Assert.assertTrue(root.containsKey(QUERY_ID));
        Assert.assertTrue(root.containsKey(ROW_ID));
        Assert.assertTrue(root.keySet().containsAll(new TreeSet<>(java.util.Arrays.asList("Airport", "Carrier", "Flight"))));
        // a relationship is nested under its source type, with the target's id and type
        Map<String, Object> departs = properties(mapping, "Flight", "DepartsFrom");
        Assert.assertTrue(departs.keySet().toString(), departs.containsKey("entityB.id") || departs.containsKey("entityB"));
        // the tag every saved element carries, and the type's own properties
        Assert.assertTrue(properties(mapping, "Airport").containsKey("tag"));
        Assert.assertTrue(properties(mapping, "Airport").containsKey("city"));
        Assert.assertTrue(properties(mapping, "Flight").containsKey("flightNum"));
    }

    @Test
    public void dragonsKeepsItsShape() throws Exception {
        Map<String, Object> mapping = ElasticIndexProviderMappingFactory.projectionMapping(ontology("../../distribution/resources/assembly/Dragons/ontology/Dragons.json"));
        Assert.assertTrue(properties(mapping, "Person").containsKey("name"));
        Assert.assertTrue(properties(mapping, "Person", "Know").containsKey("tag"));
        Assert.assertTrue(properties(mapping, "Dragon", "Fire").containsKey("tag"));
    }
}
