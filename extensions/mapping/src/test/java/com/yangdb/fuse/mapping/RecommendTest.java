package com.yangdb.fuse.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.SuggestSettings;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.api.ValidationReport;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.evidence.InMemoryEvidenceSource;
import com.yangdb.fuse.mapping.naming.InflectorNamer;
import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.mapping.spi.Recommender;
import com.yangdb.fuse.mapping.spi.Recommender.Recommendation;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

/** F32.3: the built-in recommenders' advice, on the reference data and on data set up to need it. */
public class RecommendTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Ontology otelOntology() throws Exception {
        return MAPPER.readValue(new File("../..", "examples/otel/OtelTraces.json"), Ontology.class);
    }

    private static IndexProvider otelProvider() throws Exception {
        return MAPPER.readValue(new File("../..", "examples/otel/OtelTraces-indexProvider.json"), IndexProvider.class);
    }

    private static ValidationReport validate(EvidenceSource source, Ontology o, IndexProvider p, SuggestSettings settings) {
        return new DefaultMappingAssistant(MappingPlugins.installed(), source).validate(o, p, settings);
    }

    private static List<Recommendation> of(ValidationReport r, String recommender, String element) {
        return r.recommendations.stream().filter(x -> x.recommender.equals(recommender) && x.element.equals(element)).collect(Collectors.toList());
    }

    @Test
    public void theOtelMappingGetsSizesAndHops() throws Exception {
        ValidationReport r = validate(Samples.otel(), otelOntology(), otelProvider(), null);
        Assert.assertEquals(Arrays.asList("index-mappings", "index-patterns", "query-size", "start-points"), r.recommenders);
        // keyword ids, one index by name: nothing to change
        Assert.assertTrue(r.recommendations.stream().noneMatch(x -> x.kind.equals("mapping") || x.kind.equals("pattern")));

        Recommendation start = of(r, "start-points", "ontology").get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> sizes = (Map<String, Object>) start.facts.get("sizes");
        Assert.assertEquals(2035L, ((Number) sizes.get("Span")).longValue());
        Assert.assertEquals(82L, ((Number) sizes.get("Trace")).longValue());
        Assert.assertEquals("Service", sizes.keySet().iterator().next());   // the smallest first
        Assert.assertTrue(start.advice, start.advice.startsWith("Start queries at the smaller types: Service"));

        Recommendation of = of(r, "query-size", "relation:Of").get(0);
        Assert.assertEquals(2035L, ((Number) of.facts.get("withValue")).longValue());
        Assert.assertTrue(((Number) of.facts.get("max")).longValue() >= ((Number) of.facts.get("average")).doubleValue());
        Assert.assertTrue(of.advice, of.advice.startsWith("Back from one Service over Of, a query reads"));
        Assert.assertEquals(1, of(r, "query-size", "relation:ChildOf").size());
    }

    @Test
    public void aLargeTypeGetsFilters() throws Exception {
        SuggestSettings settings = new SuggestSettings();
        settings.largeType = 500;
        ValidationReport r = validate(Samples.otel(), otelOntology(), otelProvider(), settings);
        Recommendation span = of(r, "start-points", "entity:Span").get(0);
        Assert.assertEquals(Arrays.asList("startTime", "durationInNanos"), span.facts.get("ranges"));   // dates first, then measurements
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> filters = (List<Map<String, Object>>) span.facts.get("filters");
        Assert.assertFalse(filters.isEmpty());
        Assert.assertTrue(filters.stream().noneMatch(f -> f.get("property").equals("spanId")));   // not the id
        Assert.assertTrue(span.advice, span.advice.contains("or start at Service"));
    }

    @Test
    public void aTextIdWithAKeywordSubFieldIsPatched() throws Exception {
        Map<String, String> types = Samples.otelTypes();
        types.put("spanId", "text");
        types.put("spanId.keyword", "keyword");
        InMemoryEvidenceSource source = new InMemoryEvidenceSource().mapped("otel_spans", Samples.spans(), types);
        Recommendation m = of(validate(source, otelOntology(), otelProvider(), null), "index-mappings", "entity:Span").get(0);
        Assert.assertEquals("mapping", m.kind);
        Assert.assertEquals(Collections.singletonMap("idField", "spanId.keyword"), m.change);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aTextTargetWithoutOneGetsATemplate() throws Exception {
        Map<String, String> types = Samples.otelTypes();
        types.put("parentSpanId", "text");
        InMemoryEvidenceSource source = new InMemoryEvidenceSource().mapped("otel_spans", Samples.spans(), types);
        Recommendation m = of(validate(source, otelOntology(), otelProvider(), null), "index-mappings", "relation:ChildOf").get(0);
        Map<String, Object> props = (Map<String, Object>) ((Map<String, Object>) m.change).get("mappings");
        Assert.assertEquals("keyword", ((Map<String, Object>) ((Map<String, Object>) props.get("properties")).get("parentSpanId")).get("type"));
    }

    @Test
    public void anAggregatedFieldWithoutDocValuesIsReported() throws Exception {
        InMemoryEvidenceSource source = Samples.otel().noDocValues("otel_spans", "serviceName");
        ValidationReport r = validate(source, otelOntology(), otelProvider(), null);
        Assert.assertTrue(of(r, "index-mappings", "relation:Of").get(0).advice.contains("doc_values"));
        Assert.assertTrue(of(r, "index-mappings", "relation:ChildOf").isEmpty());   // not aggregated: Span is an Event
    }

    @Test
    @SuppressWarnings("unchecked")
    public void rollingIndicesGetAPattern() throws Exception {
        List<Map<String, Object>> spans = Samples.spans();
        InMemoryEvidenceSource source = new InMemoryEvidenceSource()
                .mapped("spans-2026.11.29", spans.subList(0, 1000), Samples.otelTypes())
                .mapped("spans-2026.11.30", spans.subList(1000, spans.size()), Samples.otelTypes())
                .mapped("spans-2026.12.01", Collections.emptyList(), Samples.otelTypes());
        Suggestion s = new DefaultMappingAssistant(MappingPlugins.installed(), source)
                .suggest(new SuggestRequest(null, Arrays.asList("spans-2026.11.29", "spans-2026.11.30")));
        ValidationReport r = validate(source, s.ontology, s.indexProvider, null);
        String span = s.indexProvider.getEntities().stream().filter(e -> "Event".equals(e.getMapping())).findFirst().get().getType();
        Recommendation p = of(r, "index-patterns", "entity:" + span).get(0);
        Assert.assertEquals("spans-*", p.facts.get("pattern"));
        Assert.assertEquals(Collections.singletonList("spans-2026.12.01"), p.facts.get("more"));
        Assert.assertEquals(Collections.singletonList("spans-*"), ((Map<String, Object>) ((Map<String, Object>) p.change).get("props")).get("values"));
    }

    @Test
    public void everySuggestionGetsAdviceWithoutFailing() throws Exception {
        for (Object[] c : new Object[][]{{Samples.otel(), "otel_spans"}, {Samples.flights(), "opensearch_dashboards_sample_data_flights"},
                {Samples.dragons(), "person,dragon,own,know,idx_fire_*"}, {Samples.otelWithLogs(), "otel_*"}}) {
            DefaultMappingAssistant a = new DefaultMappingAssistant(MappingPlugins.installed(), (EvidenceSource) c[0]);
            Suggestion s = a.suggest(new SuggestRequest(null, Arrays.asList(((String) c[1]).split(","))));
            ValidationReport r = a.validate(s.ontology, s.indexProvider, null);
            Assert.assertTrue(c[1] + ": " + r.findings, r.findings.stream().noneMatch(f -> f.message.contains("recommender")));
            Assert.assertFalse(c[1].toString(), of(r, "start-points", "ontology").isEmpty());
        }
    }

    @Test
    public void aPluginRecommenderReplacesTheBuiltInOfItsName() throws Exception {
        Recommender mine = new Recommender() {
            public String name() { return "query-size"; }
            public List<Recommendation> recommend(CheckContext ctx) {
                return Collections.singletonList(new Recommendation(null, "size", "ontology", "sized by a plugin"));
            }
        };
        List<Recommender> recommenders = new ArrayList<>(MappingPlugins.installed().recommenders());
        recommenders.add(mine);
        MappingPlugins plugins = new MappingPlugins(MappingPlugins.installed().rules(), Collections.singletonList(new InflectorNamer()),
                MappingPlugins.installed().checks(), recommenders);
        ValidationReport r = new DefaultMappingAssistant(plugins, Samples.otel()).validate(otelOntology(), otelProvider(), null);
        List<Recommendation> sized = r.recommendations.stream().filter(x -> x.recommender.equals("query-size")).collect(Collectors.toList());
        Assert.assertEquals(1, sized.size());
        Assert.assertEquals("sized by a plugin", sized.get(0).advice);
    }
}
