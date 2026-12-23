package com.yangdb.fuse.executor.resource;

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.Gauge;
import com.yangdb.fuse.dispatcher.resource.store.NodeStatusResource;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class PersistantNodeStatusResourceTest {

    @Test
    public void testHeartbeatDocumentCarriesTheLoadGauges() throws Exception {
        MetricRegistry registry = new MetricRegistry();
        registry.register("threads.count", (Gauge<Integer>) () -> 7);
        Map<String, Object> document = new PersistantNodeStatusResource(null, registry).document();

        Assert.assertEquals(new java.util.HashSet<>(Arrays.asList(SystemResourceKind.FIELD, NodeStatusResource.NODE,
                PersistantNodeStatusResource.UPDATE_TIME, PersistantNodeStatusResource.DATA,
                PersistantNodeStatusResource.LOAD)), document.keySet());
        Assert.assertEquals(SystemResourceKind.NODE, document.get(SystemResourceKind.FIELD));
        //the existing data fields stay
        Assert.assertEquals(7, ((Map<?, ?>) document.get(PersistantNodeStatusResource.DATA)).get("threads.count"));
        Map<?, ?> load = (Map<?, ?>) document.get(PersistantNodeStatusResource.LOAD);
        List<String> gauges = Arrays.asList("requestsInFlight", "cursorsOpen", "processCpu", "systemCpu",
                "heapUsedBytes", "heapMaxBytes", "queryLatencyP50Seconds");
        Assert.assertTrue(load.keySet().toString(), load.keySet().containsAll(gauges));
        Assert.assertTrue(load.toString(), (Long) load.get("heapUsedBytes") > 0);
    }
}
