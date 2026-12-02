package com.yangdb.fuse.mapping;

import com.yangdb.fuse.mapping.api.SuggestSettings;
import com.yangdb.fuse.mapping.draft.DraftEntity;
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.evidence.InMemoryEvidenceSource;
import com.yangdb.fuse.mapping.naming.InflectorNamer;
import com.yangdb.fuse.mapping.rules.NamesRule;
import com.yangdb.fuse.mapping.spi.SuggestionContext;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** NamesRule: one relationship type for every source of a Field link (KNOWN_ISSUES Q25), and when not. */
public class NamesRuleTest {

    private static DraftRelation field(String source, String index, String targetIdField, String target) {
        DraftRelation r = new DraftRelation(target, DraftRelation.Kind.FIELD);
        r.pairs.add(new DraftRelation.Pair(source, target));
        r.indices.add(index);
        r.targetIdField = targetIdField;
        return r;
    }

    private static List<String> names(DraftRelation... relations) {
        SuggestionContext ctx = new SuggestionContext(new SuggestSettings(), new InMemoryEvidenceSource(), new InflectorNamer());
        ctx.draft().entities.add(new DraftEntity("Service", DraftEntity.Kind.DERIVED));
        ctx.draft().relations.addAll(Arrays.asList(relations));
        new NamesRule().apply(ctx);
        return ctx.draft().relations.stream()
                .map(r -> r.type + ":" + r.pairs.stream().map(Object::toString).collect(Collectors.joining(",")) + ":" + String.join(",", r.indices))
                .sorted().collect(Collectors.toList());
    }

    @Test
    public void oneTypeForEverySourceOfTheSameLinkField() {
        Assert.assertEquals(
                Arrays.asList("HasService:Span->Service,Log->Service,ServiceMap->Service:otel_spans,otel_logs,otel_service_map"),
                names(field("Span", "otel_spans", "serviceName", "Service"),
                        field("Log", "otel_logs", "serviceName", "Service"),
                        field("ServiceMap", "otel_service_map", "serviceName", "Service")));
    }

    @Test
    public void anotherLinkFieldStaysItsOwnTypeAndTheSharedOneKeepsItsName() {
        Assert.assertEquals(
                Arrays.asList("HasService:Span->Service,Log->Service:otel_spans,otel_logs",
                        "ServiceMapHasService:ServiceMap->Service:otel_service_map"),
                names(field("Span", "otel_spans", "serviceName", "Service"),
                        field("Log", "otel_logs", "serviceName", "Service"),
                        field("ServiceMap", "otel_service_map", "destination.domain", "Service")));
    }

    @Test
    public void aRedundantFieldOneSourceLacksKeepsTheTypesApart() {
        DraftRelation span = field("Span", "otel_spans", "traceId", "Service");
        span.redundant.put("traceGroup", new DraftRelation.RedundantRef("traceGroup", "string", Arrays.asList("entityB")));
        DraftRelation log = field("Log", "otel_logs", "traceId", "Service");
        Assert.assertEquals(Arrays.asList("LogHasService:Log->Service:otel_logs", "SpanHasService:Span->Service:otel_spans"),
                names(span, log));
    }

    @Test
    public void redundantFieldsThatDifferKeepTheTypesApart() {
        DraftRelation span = field("Span", "otel_spans", "serviceName", "Service");
        span.redundant.put("version", new DraftRelation.RedundantRef("service.version", "string", Arrays.asList("entityB")));
        DraftRelation log = field("Log", "otel_logs", "serviceName", "Service");
        log.redundant.put("version", new DraftRelation.RedundantRef("serviceVersion", "string", Arrays.asList("entityB")));
        Assert.assertEquals(Arrays.asList("LogHasService:Log->Service:otel_logs", "SpanHasService:Span->Service:otel_spans"),
                names(span, log));
    }
}
