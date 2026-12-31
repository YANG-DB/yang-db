package com.yangdb.fuse.unipop.controller.utils.map;

import org.junit.Assert;
import org.junit.Test;

import java.util.*;

/** Reading fields from a document by path, including the keyword sub-fields of dynamic mappings (ROADMAP F32). */
public class MapHelperTest {
    private static Map<String, Object> doc() {
        Map<String, Object> resource = new HashMap<>();
        resource.put("service", "checkout");
        Map<String, Object> d = new HashMap<>();
        d.put("userId", "u1");
        d.put("tags", Arrays.asList("a", "b"));
        d.put("resource", resource);
        return d;
    }

    @Test
    public void aFieldAndAnObjectPath() {
        Assert.assertEquals(Optional.of("u1"), MapHelper.value(doc(), "userId"));
        Assert.assertEquals(Optional.of("checkout"), MapHelper.value(doc(), "resource.service"));
    }

    @Test
    public void aKeywordSubFieldReadsItsParent() {
        Assert.assertEquals(Optional.of("u1"), MapHelper.value(doc(), "userId.keyword"));
        Assert.assertEquals(Optional.of("checkout"), MapHelper.value(doc(), "resource.service.keyword"));
        Assert.assertEquals(Arrays.asList("a", "b"), MapHelper.values(doc(), "tags.keyword"));
    }

    @Test
    public void testANullInAnArrayIsNoValue() {
        Map<String, Object> doc = doc();
        doc.put("num", Arrays.asList(null, "5"));
        doc.put("none", Collections.singletonList(null));
        doc.put("airport", Arrays.asList(null, Collections.singletonMap("id", Arrays.asList(null, "JFK")), Collections.singletonMap("id", "LHR")));
        Assert.assertEquals(Optional.of("5"), MapHelper.value(doc, "num"));
        Assert.assertEquals(Optional.empty(), MapHelper.value(doc, "none"));
        Assert.assertEquals(Arrays.asList("JFK", "LHR"), MapHelper.present(doc, "airport.id"));
        Assert.assertEquals("as the document has it", Arrays.asList(null, "5"), MapHelper.values(doc, "num"));
    }

    @Test
    public void nothingBeyondOneSubField() {
        Assert.assertEquals(Optional.empty(), MapHelper.value(doc(), "userId.keyword.more"));
        Assert.assertEquals(Optional.empty(), MapHelper.value(doc(), "missing.keyword"));
    }

    @Test
    public void aMultiFieldIsFetchedThroughItsParent() {
        Assert.assertArrayEquals(new String[]{"userId.keyword", "userId", "entityA.id", "name.raw", "name"},
                MapHelper.sourcePaths(Arrays.asList("userId.keyword", "entityA.id", "name.raw")));
    }
}
