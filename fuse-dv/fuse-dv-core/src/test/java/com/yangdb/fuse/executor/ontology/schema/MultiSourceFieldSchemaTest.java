package com.yangdb.fuse.executor.ontology.schema;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.*;
import java.util.stream.Collectors;

/**
 * Q25: a Field relationship stored in the documents of several types. examples/otel's {@code Of} (Span &rarr; Service),
 * with a second source added: Log &rarr; Service, logs in their own index. Each pair reads its source's indices only:
 * the source's id field can't tell the documents apart when the other source carries it too (logs have spanId).
 */
public class MultiSourceFieldSchemaTest {
    private static GraphElementSchemaProvider schema;

    @BeforeClass
    public static void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        File dir = new File("../../examples/otel");
        ObjectNode ontology = (ObjectNode) mapper.readTree(new File(dir, "OtelTraces.json"));
        ObjectNode provider = (ObjectNode) mapper.readTree(new File(dir, "OtelTraces-indexProvider.json"));

        // Log: an event entity like Span, keyed by logId, in otel_logs
        ObjectNode span = (ObjectNode) Lists.newArrayList(ontology.withArray("entityTypes")).stream()
                .filter(e -> e.get("eType").asText().equals("Span")).findFirst().orElseThrow();
        ontology.withArray("entityTypes").add(span.deepCopy().put("eType", "Log").put("name", "Log"));
        ObjectNode spanEntity = (ObjectNode) Lists.newArrayList(provider.withArray("entities")).stream()
                .filter(e -> e.get("type").asText().equals("Span")).findFirst().orElseThrow();
        ObjectNode log = spanEntity.deepCopy().put("type", "Log").put("idField", "logId");
        ((ArrayNode) log.with("props").withArray("values")).removeAll().add("otel_logs");
        provider.withArray("entities").add(log);

        // Of: Span -> Service and Log -> Service, over both indices
        ObjectNode of = (ObjectNode) Lists.newArrayList(ontology.withArray("relationshipTypes")).stream()
                .filter(r -> r.get("rType").asText().equals("Of")).findFirst().orElseThrow();
        of.withArray("ePairs").addObject().put("eTypeA", "Log").put("eTypeB", "Service").put("name", "Log->Of->Service");
        ObjectNode ofRelation = (ObjectNode) Lists.newArrayList(provider.withArray("relations")).stream()
                .filter(r -> r.get("type").asText().equals("Of")).findFirst().orElseThrow();
        ((ArrayNode) ofRelation.with("props").withArray("values")).add("otel_logs");

        Ontology o = mapper.treeToValue(ontology, Ontology.class);
        IndexProvider p = mapper.treeToValue(provider, IndexProvider.class);
        schema = new GraphElementSchemaProviderJsonFactory(p, o).get(o);
    }

    private static Map<String, Set<String>> indicesBySource(Iterable<GraphEdgeSchema> schemas, boolean sourceIsEndA) {
        Map<String, Set<String>> out = new TreeMap<>();
        for (GraphEdgeSchema s : schemas) {
            String source = (sourceIsEndA ? s.getEndA() : s.getEndB()).flatMap(GraphEdgeSchema.End::getLabel).orElse("?");
            out.put(source, Lists.newArrayList(s.getIndexPartitions().get().getIndices()).stream().collect(Collectors.toCollection(TreeSet::new)));
        }
        return out;
    }

    @Test
    public void fromTheTargetOneSchemaPerSourceEachOnItsOwnIndex() {
        Iterable<GraphEdgeSchema> in = schema.getEdgeSchemas("Service", Direction.IN, "Of");
        Map<String, Set<String>> expected = new TreeMap<>();
        expected.put("Log", Collections.singleton("otel_logs"));
        expected.put("Span", Collections.singleton("otel_spans"));
        // seen from the target, the schema's end A is the Service and end B the source
        Assert.assertEquals(expected, indicesBySource(in, false));
    }

    @Test
    public void fromEachSourceItsOwnSchema() {
        Assert.assertEquals(Collections.singletonMap("Span", Collections.singleton("otel_spans")),
                indicesBySource(schema.getEdgeSchemas("Span", Direction.OUT, "Of"), true));
        Assert.assertEquals(Collections.singletonMap("Log", Collections.singleton("otel_logs")),
                indicesBySource(schema.getEdgeSchemas("Log", Direction.OUT, "Of"), true));
    }

    @Test
    public void aSingleSourceKeepsTheRelationsIndices() {
        Assert.assertEquals(Collections.singletonMap("Span", Collections.singleton("otel_spans")),
                indicesBySource(schema.getEdgeSchemas("Span", Direction.OUT, "ChildOf"), true));
    }
}
