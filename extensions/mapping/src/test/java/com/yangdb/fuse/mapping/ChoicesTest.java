package com.yangdb.fuse.mapping;

import com.yangdb.fuse.mapping.api.Alternative;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.api.ValidationReport;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;
import org.junit.Assert;
import org.junit.Test;

import java.util.*;
import java.util.stream.Collectors;

/** F32.4: a suggestion asked again with the user's answers to its alternatives, and with new names. */
public class ChoicesTest {
    private static Suggestion suggest(EvidenceSource source, String index, Map<String, String> choices, Map<String, String> renames) {
        SuggestRequest r = new SuggestRequest(null, Collections.singletonList(index));
        if (choices != null) r.choices.putAll(choices);
        if (renames != null) r.renames.putAll(renames);
        return new DefaultMappingAssistant(MappingPlugins.installed(), source).suggest(r);
    }

    private static Set<String> entities(Suggestion s) {
        return s.indexProvider.getEntities().stream().map(Entity::getType).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Alternative alternative(Suggestion s, String element) {
        return s.alternatives.stream().filter(a -> a.element.equals(element)).findFirst().get();
    }

    @Test
    public void aKeptPropertyCanBeMadeAnEntity() throws Exception {
        Suggestion before = suggest(Samples.otel(), "otel_spans", null, null);
        Assert.assertEquals("property", alternative(before, "property:Span.kind").chosen);
        Assert.assertFalse(entities(before).contains("Kind"));

        Suggestion after = suggest(Samples.otel(), "otel_spans", Collections.singletonMap("property:Span.kind", "entity"), null);
        Assert.assertTrue(entities(after).toString(), entities(after).contains("Kind"));
        Assert.assertEquals("entity", alternative(after, "property:Span.kind").chosen);
        Relation toKind = after.indexProvider.getRelations().stream().filter(r -> "kind".equals(r.getAdditionalProperties().get("targetIdField")))
                .findFirst().get();
        Assert.assertEquals("Field", toKind.getMapping());
        ValidationReport v = new DefaultMappingAssistant(MappingPlugins.installed(), Samples.otel()).validate(after.ontology, after.indexProvider, null);
        Assert.assertTrue(v.findings.toString(), v.ok);
    }

    @Test
    public void anEntityCanBeKeptAProperty() throws Exception {
        Suggestion before = suggest(Samples.otel(), "otel_spans", null, null);
        Assert.assertTrue(entities(before).contains("Service"));
        Assert.assertEquals("entity", alternative(before, "property:Span.serviceName").chosen);   // offered both ways now

        Suggestion after = suggest(Samples.otel(), "otel_spans", Collections.singletonMap("property:Span.serviceName", "property"), null);
        Assert.assertFalse(entities(after).contains("Service"));
        EntityType span = after.ontology.getEntityTypes().stream().filter(e -> e.geteType().equals("Span")).findFirst().get();
        Assert.assertTrue(span.getProperties().contains("serviceName"));
    }

    @Test
    public void typesAndPropertiesCanBeRenamed() throws Exception {
        Map<String, String> renames = new LinkedHashMap<>();
        renames.put("Span", "Operation");
        renames.put("ParentSpan", "ChildOf");
        renames.put("Span.durationInNanos", "duration");
        renames.put("Trace.traceGroup", "group");
        Suggestion s = suggest(Samples.otel(), "otel_spans", null, renames);
        Assert.assertTrue(entities(s).contains("Operation"));
        Assert.assertFalse(entities(s).contains("Span"));
        Entity op = s.indexProvider.getEntity("Operation").get();
        Assert.assertEquals("durationInNanos", ((Map<?, ?>) op.getAdditionalProperties().get("fields")).get("duration"));
        Relation childOf = s.indexProvider.getRelation("ChildOf").get();
        Assert.assertEquals("parentSpanId", childOf.getAdditionalProperties().get("targetIdField"));
        Assert.assertTrue(s.ontology.getRelationshipTypes().stream().filter(r -> r.getrType().equals("ChildOf"))
                .flatMap(r -> r.getePairs().stream()).allMatch(p -> p.geteTypeA().equals("Operation") && p.geteTypeB().equals("Operation")));
        Relation in = s.indexProvider.getRelations().stream().filter(r -> "traceId".equals(r.getAdditionalProperties().get("targetIdField"))).findFirst().get();
        Assert.assertEquals("group", in.getRedundant().get(0).getName());
        Assert.assertEquals("traceGroup", in.getRedundant().get(0).getRedundantName());
        Assert.assertTrue(s.evidence.stream().anyMatch(e -> e.element.equals("entity:Operation")));
        Assert.assertTrue(s.evidence.stream().noneMatch(e -> e.element.equals("entity:Span") || e.element.startsWith("property:Span.")));
        Assert.assertTrue(s.alternatives.stream().anyMatch(a -> a.element.equals("property:Operation.kind")));
        ValidationReport v = new DefaultMappingAssistant(MappingPlugins.installed(), Samples.otel()).validate(s.ontology, s.indexProvider, null);
        Assert.assertTrue(v.findings.toString(), v.ok);
    }

    @Test
    public void aBadRenameIsANote() throws Exception {
        Map<String, String> renames = new LinkedHashMap<>();
        renames.put("Nothing", "X");
        renames.put("Span", "Service");   // taken
        Suggestion s = suggest(Samples.otel(), "otel_spans", null, renames);
        Assert.assertTrue(entities(s).contains("Span"));
        Assert.assertEquals(2, s.notes.stream().filter(n -> n.startsWith("rename ")).count());
    }
}
