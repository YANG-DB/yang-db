package com.yangdb.fuse.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.api.ValidationReport;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.evidence.InMemoryEvidenceSource;
import com.yangdb.fuse.mapping.naming.InflectorNamer;
import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.Props;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * F32.2: the checks pass the hand-written mappings and every suggestion, and catch seeded mistakes (ROADMAP F32.6:
 * a text-typed id, a non-unique idField, a wrong target field, a missing index, and more).
 */
public class ValidateTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Ontology ontology(String path) throws Exception {
        return MAPPER.readValue(new File("../..", path), Ontology.class);
    }

    private static IndexProvider provider(String path) throws Exception {
        return MAPPER.readValue(new File("../..", path), IndexProvider.class);
    }

    private static ValidationReport validate(EvidenceSource source, Ontology o, IndexProvider p) {
        return new DefaultMappingAssistant(MappingPlugins.installed(), source).validate(o, p, null);
    }

    private static List<CheckResult> errors(ValidationReport r) {
        return r.findings.stream().filter(f -> f.severity == ERROR).collect(Collectors.toList());
    }

    private static boolean has(ValidationReport r, CheckResult.Severity severity, String check, String element) {
        return r.findings.stream().anyMatch(f -> f.severity == severity && f.check.equals(check) && f.element.equals(element));
    }

    /** a copy, through JSON: the tests change it */
    private static <T> T copy(T value, Class<T> type) throws Exception {
        return MAPPER.readValue(MAPPER.writeValueAsString(value), type);
    }

    // ---------------------------------------------------------------- what passes

    @Test
    public void theHandWrittenOtelMappingPasses() throws Exception {
        ValidationReport r = validate(Samples.otel(), ontology("examples/otel/OtelTraces.json"), provider("examples/otel/OtelTraces-indexProvider.json"));
        Assert.assertTrue(errors(r).toString(), r.ok);
        Assert.assertEquals(Arrays.asList("counts", "derived", "fields", "filters", "indices", "link-coverage", "ontology-match", "unique-ids"), r.checks);
        CheckResult spans = r.findings.stream().filter(f -> f.check.equals("counts") && f.element.equals("entity:Span")).findFirst().get();
        Assert.assertEquals(2035L, ((Number) spans.facts.get("count")).longValue());
        Assert.assertTrue(has(r, INFO, "link-coverage", "relation:ChildOf"));
    }

    @Test
    public void theHandWrittenFlightsMappingPasses() throws Exception {
        ValidationReport r = validate(Samples.flights(), ontology("examples/flights/event/FlightEvents.json"),
                provider("examples/flights/event/FlightEvents-indexProvider.json"));
        Assert.assertTrue(errors(r).toString(), r.ok);
    }

    @Test
    public void everySuggestionPasses() throws Exception {
        for (Object[] c : new Object[][]{{Samples.otel(), "otel_spans"}, {Samples.flights(), "opensearch_dashboards_sample_data_flights"},
                {Samples.dragons(), "person,dragon,own,know,idx_fire_*"}, {Samples.otelWithLogs(), "otel_*"}}) {
            EvidenceSource source = (EvidenceSource) c[0];
            DefaultMappingAssistant a = new DefaultMappingAssistant(MappingPlugins.installed(), source);
            Suggestion s = a.suggest(new SuggestRequest(null, Arrays.asList(((String) c[1]).split(","))));
            ValidationReport r = a.validate(s.ontology, s.indexProvider, null);
            Assert.assertTrue(c[1] + ": " + errors(r), r.ok);
        }
    }

    // ---------------------------------------------------------------- seeded mistakes

    @Test
    public void aTextIdFieldIsAnError() throws Exception {
        Map<String, String> types = Samples.otelTypes();
        types.put("spanId", "text");
        InMemoryEvidenceSource source = new InMemoryEvidenceSource().mapped("otel_spans", Samples.spans(), types);
        ValidationReport r = validate(source, ontology("examples/otel/OtelTraces.json"), provider("examples/otel/OtelTraces-indexProvider.json"));
        Assert.assertFalse(r.ok);
        Assert.assertTrue(r.findings.toString(), has(r, ERROR, "fields", "entity:Span"));
        // the other checks leave it to fields, instead of failing on it
        Assert.assertTrue(r.findings.toString(), r.findings.stream().noneMatch(f -> f.message.startsWith("the check ")));
    }

    @Test
    public void aNonUniqueIdFieldIsAnError() throws Exception {
        IndexProvider p = provider("examples/otel/OtelTraces-indexProvider.json");
        p.getEntity("Span").get().getAdditionalProperties().put("idField", "traceId");
        ValidationReport r = validate(Samples.otel(), ontology("examples/otel/OtelTraces.json"), p);
        Assert.assertFalse(r.ok);
        CheckResult e = r.findings.stream().filter(f -> f.check.equals("unique-ids")).findFirst().get();
        Assert.assertEquals(ERROR, e.severity);
        Assert.assertEquals(82L, ((Number) e.facts.get("distinct")).longValue());
    }

    @Test
    public void aWrongTargetFieldIsAnError() throws Exception {
        IndexProvider p = provider("examples/otel/OtelTraces-indexProvider.json");
        p.getRelation("ChildOf").get().getAdditionalProperties().put("targetIdField", "parentId");
        ValidationReport r = validate(Samples.otel(), ontology("examples/otel/OtelTraces.json"), p);
        Assert.assertTrue(has(r, ERROR, "fields", "relation:ChildOf"));
    }

    @Test
    public void aMissingIndexIsAnError() throws Exception {
        IndexProvider p = provider("examples/otel/OtelTraces-indexProvider.json");
        Props props = p.getEntity("Span").get().getProps();
        props.setValues(Collections.singletonList("otel_spans_typo"));
        ValidationReport r = validate(Samples.otel(), ontology("examples/otel/OtelTraces.json"), p);
        Assert.assertTrue(has(r, ERROR, "indices", "entity:Span"));
    }

    @Test
    public void aTypeMissingFromTheOntologyIsAnError() throws Exception {
        IndexProvider p = provider("examples/otel/OtelTraces-indexProvider.json");
        Entity ghost = copy(p.getEntity("Service").get(), Entity.class);
        ghost.setType("Ghost");
        List<Entity> entities = new ArrayList<>(p.getEntities());   // getEntities() returns a new list
        entities.add(ghost);
        p.setEntities(entities);
        ValidationReport r = validate(Samples.otel(), ontology("examples/otel/OtelTraces.json"), p);
        Assert.assertTrue(has(r, ERROR, "ontology-match", "entity:Ghost"));
    }

    /** ROADMAP F51.1: a Filter entity of Flight whose query is {@code query} */
    private static ValidationReport flightsWithFilter(Map<String, Object> query) throws Exception {
        Ontology o = ontology("examples/flights/event/FlightEvents.json");
        EntityType cancelled = copy(o.getEntityTypes().stream().filter(e -> e.geteType().equals("Flight")).findFirst().get(), EntityType.class);
        cancelled.seteType("CancelledFlight");
        cancelled.setName("CancelledFlight");
        o.getEntityTypes().add(cancelled);
        IndexProvider p = provider("examples/flights/event/FlightEvents-indexProvider.json");
        Map<String, Object> filter = new LinkedHashMap<>();   // as registered: through JSON
        filter.put("type", "CancelledFlight");
        filter.put("mapping", "Filter");
        filter.put("of", "Flight");
        filter.put("query", query);
        List<Entity> entities = new ArrayList<>(p.getEntities());
        entities.add(MAPPER.convertValue(filter, Entity.class));
        p.setEntities(entities);
        return validate(Samples.flights(), o, p);
    }

    private static String show(List<CheckResult> findings) {
        return findings.stream().map(f -> f.severity + " " + f.check + " " + f.element + ": " + f.message).collect(Collectors.joining("\n"));
    }

    private static Map<String, Object> clause(String name, Object body) {
        return Collections.singletonMap(name, body);
    }

    @Test
    public void testFilterEntityOnAFieldOfItsBasePasses() throws Exception {
        ValidationReport r = flightsWithFilter(clause("term", clause("Cancelled", true)));
        Assert.assertTrue(r.checks.contains("filters"));
        Assert.assertTrue(show(r.findings), r.findings.stream().noneMatch(f -> f.check.equals("filters") && f.severity != INFO));
    }

    @Test
    public void testFilterEntityReadingAFieldNoBaseIndexHasIsAnError() throws Exception {
        ValidationReport r = flightsWithFilter(clause("term", clause("Canceled", true)));
        Assert.assertTrue(show(r.findings), has(r, ERROR, "filters", "entity:CancelledFlight"));
        Assert.assertFalse(r.ok);
    }

    @Test
    public void testFilterEntityWithAScriptClauseIsAnError() throws Exception {
        ValidationReport r = flightsWithFilter(clause("script", clause("script", "doc['Cancelled'].value")));
        Assert.assertTrue(show(r.findings), has(r, ERROR, "filters", "indexProvider"));
    }

    @Test
    public void aDerivedEntityNothingPointsAtIsAnError() throws Exception {
        Ontology o = ontology("examples/otel/OtelTraces.json");
        IndexProvider p = provider("examples/otel/OtelTraces-indexProvider.json");
        EntityType orphan = copy(o.getEntityTypes().stream().filter(e -> e.geteType().equals("Service")).findFirst().get(), EntityType.class);
        orphan.seteType("Region");
        orphan.setName("Region");
        o.getEntityTypes().add(orphan);
        Entity region = copy(p.getEntity("Service").get(), Entity.class);
        region.setType("Region");
        List<Entity> entities = new ArrayList<>(p.getEntities());
        entities.add(region);
        p.setEntities(entities);
        ValidationReport r = validate(Samples.otel(), o, p);
        Assert.assertTrue(has(r, ERROR, "derived", "entity:Region"));
    }

    @Test
    public void danglingLinksAreAWarningWithExamples() throws Exception {
        // the logs' spanIds point to spans the span index doesn't have
        List<Map<String, Object>> logs = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            logs.add(Samples.doc("logId", "log-" + i, "spanId", i % 2 == 0 ? "missing-" + i : Samples.spans().get(i).get("spanId"),
                    "traceId", "t" + (i % 7), "serviceName", "svc" + (i % 3)));
        }
        Map<String, String> lt = new HashMap<>();
        for (String f : Arrays.asList("logId", "spanId", "traceId", "serviceName")) lt.put(f, "keyword");
        InMemoryEvidenceSource bad = new InMemoryEvidenceSource().mapped("otel_spans", Samples.spans(), Samples.otelTypes()).mapped("otel_logs", logs, lt);
        Suggestion s = new DefaultMappingAssistant(MappingPlugins.installed(), Samples.otelWithLogs())
                .suggest(new SuggestRequest(null, Collections.singletonList("otel_*")));
        ValidationReport r = validate(bad, s.ontology, s.indexProvider);
        String logSpan = s.indexProvider.getRelations().stream().filter(x -> "spanId".equals(x.getAdditionalProperties().get("targetIdField")))
                .findFirst().get().getType();
        CheckResult w = r.findings.stream().filter(f -> f.check.equals("link-coverage") && f.element.equals("relation:" + logSpan)).findFirst().get();
        Assert.assertEquals(WARNING, w.severity);
        Assert.assertFalse(((List<?>) w.facts.get("dangling")).isEmpty());
    }

    // ---------------------------------------------------------------- plugins

    @Test
    public void aPluginCheckRunsAndReplacesTheBuiltInOfItsName() throws Exception {
        MappingCheck quiet = new MappingCheck() {
            public String name() { return "counts"; }
            public List<CheckResult> check(CheckContext ctx) {
                return Collections.singletonList(ctx.finding(INFO, "ontology", "counted by a plugin"));
            }
        };
        List<MappingCheck> checks = new ArrayList<>(MappingPlugins.installed().checks());
        checks.add(quiet);
        MappingPlugins plugins = new MappingPlugins(MappingPlugins.installed().rules(), Collections.singletonList(new InflectorNamer()),
                checks, Collections.emptyList());
        ValidationReport r = new DefaultMappingAssistant(plugins, Samples.otel())
                .validate(ontology("examples/otel/OtelTraces.json"), provider("examples/otel/OtelTraces-indexProvider.json"), null);
        List<CheckResult> counts = r.findings.stream().filter(f -> f.check.equals("counts")).collect(Collectors.toList());
        Assert.assertEquals(1, counts.size());
        Assert.assertEquals("counted by a plugin", counts.get(0).message);
    }
}
