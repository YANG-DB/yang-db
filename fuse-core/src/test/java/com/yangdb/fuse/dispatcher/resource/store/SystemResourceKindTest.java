package com.yangdb.fuse.dispatcher.resource.store;

import org.junit.Assert;
import org.junit.Test;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.ExistsQueryBuilder;
import org.opensearch.index.query.TermQueryBuilder;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class SystemResourceKindTest {

    @Test
    public void matchesOwnKind() {
        Assert.assertTrue(SystemResourceKind.matches(source(SystemResourceKind.QUERY), SystemResourceKind.QUERY));
        Assert.assertTrue(SystemResourceKind.matches(source(SystemResourceKind.NODE), SystemResourceKind.NODE));
    }

    @Test
    public void rejectsOtherKind() {
        Assert.assertFalse(SystemResourceKind.matches(source(SystemResourceKind.NODE), SystemResourceKind.QUERY));
        Assert.assertFalse(SystemResourceKind.matches(source(SystemResourceKind.QUERY), SystemResourceKind.NODE));
        Assert.assertFalse(SystemResourceKind.matches(null, SystemResourceKind.QUERY));
    }

    @Test
    public void legacyDocumentWithoutKindMatchesEveryKind() {
        Map<String, Object> legacy = Collections.singletonMap("name", "q1");
        Assert.assertTrue(SystemResourceKind.matches(legacy, SystemResourceKind.QUERY));
        Assert.assertTrue(SystemResourceKind.matches(legacy, SystemResourceKind.NODE));
    }

    @Test
    public void filterKeepsKindOrMissingKind() {
        BoolQueryBuilder filter = (BoolQueryBuilder) SystemResourceKind.filter(SystemResourceKind.QUERY);
        Assert.assertEquals("1", filter.minimumShouldMatch());
        Assert.assertEquals(2, filter.should().size());
        TermQueryBuilder term = (TermQueryBuilder) filter.should().get(0);
        Assert.assertEquals(SystemResourceKind.FIELD, term.fieldName());
        Assert.assertEquals(SystemResourceKind.QUERY, term.value());
        BoolQueryBuilder missing = (BoolQueryBuilder) filter.should().get(1);
        Assert.assertEquals(SystemResourceKind.FIELD, ((ExistsQueryBuilder) missing.mustNot().get(0)).fieldName());
    }

    @Test
    public void mappingIsUntypedKeyword() {
        Map<String, Object> mapping = SystemResourceKind.mapping();
        Assert.assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("properties", "_meta")), mapping.keySet());
        Map<?, ?> kind = (Map<?, ?>) ((Map<?, ?>) mapping.get("properties")).get(SystemResourceKind.FIELD);
        Assert.assertEquals("keyword", kind.get("type"));
    }

    @Test
    public void mappingIsVersioned() {
        Map<?, ?> meta = (Map<?, ?>) SystemResourceKind.mapping().get("_meta");
        Assert.assertEquals(SystemResourceKind.MAPPING_VERSION, meta.get(SystemResourceKind.MAPPING_VERSION_FIELD));
        Assert.assertEquals(5, SystemResourceKind.MAPPING_VERSION);
    }

    @Test
    public void mappingKeepsLargeJsonOutOfTheIndex() {
        Map<?, ?> properties = (Map<?, ?>) SystemResourceKind.mapping().get("properties");
        for (String field : new String[]{"request", "query", "asg", "plan", "data", "dataType"}) {
            Map<?, ?> f = (Map<?, ?>) properties.get(field);
            Assert.assertEquals(false, f.get("index"));
            Assert.assertEquals(false, f.get("doc_values"));
        }
        Assert.assertEquals("keyword", ((Map<?, ?>) properties.get("cursorId")).get("type"));
    }

    @Test
    public void testPageFieldsAreMappedForLookupAndExpiry() {
        Map<?, ?> properties = (Map<?, ?>) SystemResourceKind.mapping().get("properties");
        Assert.assertEquals("keyword", ((Map<?, ?>) properties.get("pageId")).get("type"));
        Assert.assertNull(((Map<?, ?>) properties.get("pageId")).get("index"));
        Assert.assertEquals("long", ((Map<?, ?>) properties.get(SystemResourceKind.EXPIRES_AT)).get("type"));
    }

    @Test
    public void testCursorEngineAndHeartbeatAreMapped() {
        Map<?, ?> properties = (Map<?, ?>) SystemResourceKind.mapping().get("properties");
        Assert.assertEquals("keyword", ((Map<?, ?>) properties.get(SystemResourceKind.ENGINE)).get("type"));
        Assert.assertEquals("long", ((Map<?, ?>) properties.get(SystemResourceKind.HEARTBEAT)).get("type"));
    }

    @Test
    public void testApiKeyAndOwnerFieldsAreMappedAndTheSecretHashIsNotIndexed() {
        Map<?, ?> properties = (Map<?, ?>) SystemResourceKind.mapping().get("properties");
        for (String field : new String[]{SystemResourceKind.OWNER, "role", "createdBy"}) {
            Assert.assertEquals(field, "keyword", ((Map<?, ?>) properties.get(field)).get("type"));
            Assert.assertNull(field, ((Map<?, ?>) properties.get(field)).get("index"));
        }
        Assert.assertEquals(false, ((Map<?, ?>) properties.get("secretHash")).get("index"));
        for (String field : new String[]{"created", "expires", "revoked", "lastUsed"})
            Assert.assertEquals(field, "long", ((Map<?, ?>) properties.get(field)).get("type"));
    }

    @Test
    public void testAQueryFilterNeverMatchesAnApiKeyDocument() {
        Map<String, Object> key = new HashMap<>();
        key.put(SystemResourceKind.FIELD, SystemResourceKind.API_KEY);
        Assert.assertFalse(SystemResourceKind.matches(key, SystemResourceKind.QUERY));
        Assert.assertFalse(SystemResourceKind.matches(key, SystemResourceKind.CURSOR));
        Assert.assertTrue(SystemResourceKind.isExactly(key, SystemResourceKind.API_KEY));
    }

    @Test
    public void exactMatchRejectsLegacyDocumentWithoutKind() {
        Assert.assertTrue(SystemResourceKind.isExactly(source(SystemResourceKind.CURSOR), SystemResourceKind.CURSOR));
        Assert.assertFalse(SystemResourceKind.isExactly(source(SystemResourceKind.QUERY), SystemResourceKind.CURSOR));
        Assert.assertFalse(SystemResourceKind.isExactly(Collections.singletonMap("name", "q1"), SystemResourceKind.CURSOR));
        Assert.assertFalse(SystemResourceKind.isExactly(null, SystemResourceKind.CURSOR));
    }

    private static Map<String, Object> source(String kind) {
        Map<String, Object> source = new HashMap<>();
        source.put(SystemResourceKind.FIELD, kind);
        source.put("name", "x");
        return source;
    }
}
