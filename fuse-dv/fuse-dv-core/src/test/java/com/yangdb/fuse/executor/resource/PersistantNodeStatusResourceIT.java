package com.yangdb.fuse.executor.resource;

import com.codahale.metrics.Gauge;
import com.codahale.metrics.MetricRegistry;
import com.yangdb.test.BaseITMarker;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.action.admin.indices.delete.DeleteIndexRequest;
import org.opensearch.action.admin.indices.exists.indices.IndicesExistsRequest;
import org.opensearch.common.settings.Settings;

import java.net.InetAddress;
import java.util.Map;

import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.client;

/**
 * The node heartbeat ({@code fuse_node_info}) against a live index.
 */
public class PersistantNodeStatusResourceIT implements BaseITMarker {

    @Before
    @After
    public void dropIndex() {
        if (client.admin().indices().exists(new IndicesExistsRequest(PersistantNodeStatusResource.SYSTEM)).actionGet().isExists())
            client.admin().indices().delete(new DeleteIndexRequest(PersistantNodeStatusResource.SYSTEM)).actionGet();
    }

    /**
     * KNOWN_ISSUES Q71: where the cluster doesn't auto-create indices, the first heartbeat makes the engine create the
     * index with its own mapping and the next one is stored in it
     */
    @Test
    public void testHeartbeatIsStoredInTheIndexTheEngineCreates() throws Exception {
        MetricRegistry registry = new MetricRegistry();
        registry.register("threads.count", (Gauge<Integer>) () -> 7);
        PersistantNodeStatusResource resource = new PersistantNodeStatusResource(client, registry);
        autoCreateIndex("false");
        try {
            Assert.assertFalse(resource.report());
            Assert.assertTrue(resource.report());
        } finally {
            autoCreateIndex(null);
        }
        Map<String, Object> stored = client.prepareGet(PersistantNodeStatusResource.SYSTEM, InetAddress.getLocalHost().getHostAddress())
                .get().getSourceAsMap();
        Assert.assertEquals(7, ((Map<?, ?>) stored.get(PersistantNodeStatusResource.DATA)).get("threads.count"));
    }

    private static void autoCreateIndex(String value) {
        client.admin().cluster().prepareUpdateSettings()
                .setTransientSettings(Settings.builder().put("action.auto_create_index", value)).get();
    }
}
