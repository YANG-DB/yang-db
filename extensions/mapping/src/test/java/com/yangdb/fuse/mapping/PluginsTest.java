package com.yangdb.fuse.mapping;

import com.yangdb.fuse.mapping.api.Confidence;
import com.yangdb.fuse.mapping.api.PluginInfo;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.naming.InflectorNamer;
import com.yangdb.fuse.mapping.spi.*;
import org.junit.Assert;
import org.junit.Test;

import java.util.*;
import java.util.stream.Collectors;

/** The plugin contract: discovery, order, replacing a built-in rule, a namer of higher priority. */
public class PluginsTest {
    @Test
    public void builtInsAreFoundLikeAnyPlugin() {
        List<String> rules = MappingPlugins.installed().rules().stream().map(SuggestionRule::name).collect(Collectors.toList());
        Assert.assertEquals(Arrays.asList("native-layout", "event-index", "link", "derived-entity", "merge", "names", "renames"), rules);
        List<PluginInfo> listed = MappingPlugins.installed().describe();
        Assert.assertTrue(listed.stream().anyMatch(p -> p.kind.equals("namer") && p.name.equals("inflector")));
        Assert.assertEquals("DETECT", listed.get(0).phase);
    }

    @Test
    public void aPluginRuleRunsInItsPhase() throws Exception {
        List<String> seen = new ArrayList<>();
        SuggestionRule audit = rule("audit", Phase.FINISH, 50, ctx -> {
            seen.add(ctx.draft().entities.stream().map(e -> e.type).sorted().collect(Collectors.joining(",")));
            ctx.note("audited");
        });
        Suggestion s = assistant(withRule(audit), Samples.otel()).suggest(new SuggestRequest(null, Collections.singletonList("otel_spans")));
        Assert.assertEquals(Collections.singletonList("Service,Span,Trace"), seen);
        Assert.assertTrue(s.notes.contains("audited"));
    }

    @Test
    public void aPluginRuleReplacesTheBuiltInOfItsName() throws Exception {
        // a "merge" that makes every remaining key a property: no derived entities
        SuggestionRule noMerge = rule("merge", Phase.MERGE, 100, ctx -> ctx.note("merge replaced"));
        MappingPlugins plugins = withRule(noMerge);
        Assert.assertEquals(1, plugins.rules().stream().filter(r -> r.name().equals("merge")).count());
        Suggestion s = assistant(plugins, Samples.otel()).suggest(new SuggestRequest(null, Collections.singletonList("otel_spans")));
        Assert.assertTrue(s.notes.contains("merge replaced"));
        Assert.assertFalse(s.indexProvider.getEntity("Service").isPresent());
    }

    @Test
    public void theNamerOfHighestPriorityNamesWithTheBuiltInAsFallback() throws Exception {
        Namer services = new Namer() {
            public String name() { return "services"; }
            public int priority() { return 10; }
            public String entityOfIndex(String index) { return index.contains("span") ? "Operation" : null; }
            public String entityOfFields(List<String> fields) { return null; }
            public String relationOfField(String sourceType, String field, String targetType) { return field.equals("serviceName") ? "RunsOn" : null; }
            public String propertyOfField(String keyField, String field) { return null; }
        };
        MappingPlugins plugins = new MappingPlugins(MappingPlugins.installed().rules(), Arrays.asList(new InflectorNamer(), services),
                Collections.emptyList(), Collections.emptyList());
        Suggestion s = assistant(plugins, Samples.otel()).suggest(new SuggestRequest(null, Collections.singletonList("otel_spans")));
        Assert.assertTrue(s.indexProvider.getEntity("Operation").isPresent());
        Assert.assertTrue(s.indexProvider.getRelation("RunsOn").isPresent());
        Assert.assertTrue(s.indexProvider.getEntity("Service").isPresent());   // the fallback named it
    }

    private static MappingPlugins withRule(SuggestionRule extra) {
        List<SuggestionRule> rules = new ArrayList<>(MappingPlugins.installed().rules());
        rules.add(extra);
        return new MappingPlugins(rules, Collections.singletonList(new InflectorNamer()), Collections.emptyList(), Collections.emptyList());
    }

    private static DefaultMappingAssistant assistant(MappingPlugins plugins, EvidenceSource source) {
        return new DefaultMappingAssistant(plugins, source);
    }

    private static SuggestionRule rule(String name, Phase phase, int order, java.util.function.Consumer<SuggestionContext> body) {
        return new SuggestionRule() {
            public String name() { return name; }
            public Phase phase() { return phase; }
            public int order() { return order; }
            public void apply(SuggestionContext context) { body.accept(context); }
        };
    }
}
