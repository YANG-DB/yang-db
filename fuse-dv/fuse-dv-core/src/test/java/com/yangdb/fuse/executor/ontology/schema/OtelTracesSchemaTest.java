package com.yangdb.fuse.executor.ontology.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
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
import java.util.Optional;

/** ROADMAP S2: OpenTelemetry spans (examples/otel). A Field relationship between two Event entities: span -> parent span. */
public class OtelTracesSchemaTest {
    private static GraphElementSchemaProvider schema;

    @BeforeClass
    public static void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        File dir = new File("../../examples/otel");
        Ontology ontology = mapper.readValue(new File(dir, "OtelTraces.json"), Ontology.class);
        IndexProvider provider = mapper.readValue(new File(dir, "OtelTraces-indexProvider.json"), IndexProvider.class);
        schema = new GraphElementSchemaProviderJsonFactory(provider, ontology).get(ontology);
    }

    @Test
    public void spansAreKeyedBySpanId() {
        Assert.assertEquals(Optional.of("spanId"), schema.getVertexSchemas("Span").iterator().next().getIdField());
        Assert.assertTrue(Iterables.isEmpty(schema.getVertexSchemas("Service")));
        Assert.assertTrue(Iterables.isEmpty(schema.getVertexSchemas("Trace")));
    }

    @Test
    public void childToParentAndParentToChildren() {
        GraphEdgeSchema up = Iterables.getOnlyElement(schema.getEdgeSchemas("Span", Direction.OUT, "ChildOf"));
        Assert.assertEquals(Collections.singletonList("spanId"), Lists.newArrayList(up.getEndA().get().getIdFields()));
        Assert.assertEquals(Collections.singletonList("parentSpanId"), Lists.newArrayList(up.getEndB().get().getIdFields()));
        GraphEdgeSchema down = Iterables.getOnlyElement(schema.getEdgeSchemas("Span", Direction.IN, "ChildOf"));
        Assert.assertEquals(Collections.singletonList("parentSpanId"), Lists.newArrayList(down.getEndA().get().getIdFields()));
        Assert.assertEquals(Collections.singletonList("spanId"), Lists.newArrayList(down.getEndB().get().getIdFields()));
    }
}
