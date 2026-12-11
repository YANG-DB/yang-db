package com.yangdb.fuse.model.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.JsonTreeAssert;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class AiContextTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private static final String AI = "{\"description\":\"A dragon\",\"synonyms\":[\"wyrm\",\"drake\"],"
            + "\"instructions\":\"Use name to look it up\",\"exampleQuestions\":[\"Which dragons are red?\"]}";

    @Test
    public void testEntityTypeRoundTripWithAiContext() throws Exception {
        String json = "{\"eType\":\"Dragon\",\"name\":\"Dragon\",\"aiContext\":" + AI + "}";
        EntityType type = mapper.readValue(json, EntityType.class);
        Assert.assertEquals("A dragon", type.getAiContext().getDescription());
        Assert.assertEquals(Arrays.asList("wyrm", "drake"), type.getAiContext().getSynonyms());
        JsonTreeAssert.assertJsonMatches(AI, mapper.writeValueAsString(type.getAiContext()));
        Assert.assertEquals(AI, JsonTreeAssert.parse(mapper.writeValueAsString(type)).get("aiContext").toString());
    }

    @Test
    public void testEntityTypeWithoutAiContextOmitsField() throws Exception {
        EntityType type = mapper.readValue("{\"eType\":\"Dragon\",\"name\":\"Dragon\"}", EntityType.class);
        Assert.assertNull(type.getAiContext());
        Assert.assertFalse(JsonTreeAssert.parse(mapper.writeValueAsString(type)).has("aiContext"));
    }

    @Test
    public void testRelationshipTypeRoundTrip() throws Exception {
        RelationshipType rel = mapper.readValue("{\"rType\":\"fire\",\"name\":\"fire\",\"aiContext\":" + AI + "}", RelationshipType.class);
        Assert.assertEquals("Use name to look it up", rel.getAiContext().getInstructions());
        Assert.assertEquals(AI, JsonTreeAssert.parse(mapper.writeValueAsString(rel)).get("aiContext").toString());
        RelationshipType plain = mapper.readValue("{\"rType\":\"fire\",\"name\":\"fire\"}", RelationshipType.class);
        Assert.assertFalse(JsonTreeAssert.parse(mapper.writeValueAsString(plain)).has("aiContext"));
    }

    @Test
    public void testPropertyRoundTripAndClone() throws Exception {
        Property p = mapper.readValue("{\"pType\":\"name\",\"name\":\"name\",\"type\":\"string\",\"aiContext\":" + AI + "}", Property.class);
        Assert.assertEquals(Collections.singletonList("Which dragons are red?"), p.getAiContext().getExampleQuestions());
        Assert.assertEquals(AI, JsonTreeAssert.parse(mapper.writeValueAsString(new Property(p))).get("aiContext").toString());
        Property plain = mapper.readValue("{\"pType\":\"name\",\"name\":\"name\",\"type\":\"string\"}", Property.class);
        Assert.assertFalse(JsonTreeAssert.parse(mapper.writeValueAsString(plain)).has("aiContext"));
    }

    @Test
    public void testOntologyKeepsAiContextThroughCopy() throws Exception {
        String json = "{\"ont\":\"X\",\"entityTypes\":[{\"eType\":\"Dragon\",\"name\":\"Dragon\",\"aiContext\":" + AI + "}],"
                + "\"relationshipTypes\":[],\"properties\":[{\"pType\":\"name\",\"name\":\"name\",\"type\":\"string\",\"aiContext\":" + AI + "}]}";
        Ontology ontology = new Ontology(mapper.readValue(json, Ontology.class));
        Assert.assertEquals("A dragon", ontology.getEntityTypes().get(0).getAiContext().getDescription());
        Assert.assertEquals("A dragon", ontology.getProperties().iterator().next().getAiContext().getDescription());
    }
}
