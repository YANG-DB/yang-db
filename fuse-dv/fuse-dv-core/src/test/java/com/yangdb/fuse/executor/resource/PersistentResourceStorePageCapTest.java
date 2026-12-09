package com.yangdb.fuse.executor.resource;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType;
import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * F35.2: a page is saved only when its rows' JSON fits {@code fuse.resources.pageMaxBytes}; a larger page is still
 * returned by the engine, only not saved. No OpenSearch here: a store whose client is never reached.
 */
public class PersistentResourceStorePageCapTest {

    private static final CsvQueryResult ROWS = new CsvQueryResult(new String[]{"Dragon_1,Fire", "Dragon_2,Ice"});

    private static PersistentResourceStore store(int pageMaxBytes) {
        PersistentResourceStore store = new PersistentResourceStore(() -> null, new ObjectMapper(), Collections.emptySet());
        store.setPageMaxBytes(pageMaxBytes);
        return store;
    }

    private static int size() throws Exception {
        return new ObjectMapper().writeValueAsString(ROWS).getBytes(StandardCharsets.UTF_8).length;
    }

    @Test
    public void testPageUnderTheCapIsSaved() throws Exception {
        Assert.assertTrue(store(size() + 1).pageJson("q/1/1", ROWS).isPresent());
    }

    @Test
    public void testPageAtTheCapIsSaved() throws Exception {
        Assert.assertEquals(new ObjectMapper().writeValueAsString(ROWS), store(size()).pageJson("q/1/1", ROWS).get());
    }

    @Test
    public void testPageOverTheCapIsNotSaved() throws Exception {
        PersistentResourceStore store = store(size() - 1);
        Assert.assertFalse(store.pageJson("q/1/1", ROWS).isPresent());
        //not written: the (absent) client is never called
        QueryMetadata query = new QueryMetadata(StorageType._volatile, "q", "q", false, System.currentTimeMillis(), 60000);
        Assert.assertFalse(store.addPageResource("q", "1", new PageResource<>("1", ROWS, 5, 0).withActualSize(2).available(), query));
    }

    @Test
    public void testDefaultCapIsHalfAMegabyte() throws Exception {
        Assert.assertEquals(512 * 1024, PersistentResourceStore.DEFAULT_PAGE_MAX_BYTES);
        PersistentResourceStore store = store(0);
        store.setPageMaxBytes(null);
        Assert.assertTrue(store.pageJson("q/1/1", ROWS).isPresent());
        Assert.assertFalse("0 saves no page", store(0).pageJson("q/1/1", ROWS).isPresent());
    }
}
