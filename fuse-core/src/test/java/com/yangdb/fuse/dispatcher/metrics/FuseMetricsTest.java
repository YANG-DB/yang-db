package com.yangdb.fuse.dispatcher.metrics;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */


import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.Assert;
import org.junit.Test;

public class FuseMetricsTest {
    private static String scrape() {
        return FuseMetrics.registry().scrape();
    }

    @Test
    public void testQueryTimerPerLanguage() {
        FuseMetrics.recordQuery("cypher", 5_000_000);
        FuseMetrics.recordQuery("cypher", 7_000_000);
        FuseMetrics.recordQuery("sparql", 1_000_000);
        Assert.assertEquals(2, FuseMetrics.registry().get(FuseMetrics.QUERY_LATENCY).tag("language", "cypher").timer().count());
        Assert.assertEquals(1, FuseMetrics.registry().get(FuseMetrics.QUERY_LATENCY).tag("language", "sparql").timer().count());
        String text = scrape();
        Assert.assertTrue(text, text.contains("fuse_query_latency_seconds_count{language=\"cypher\"} 2"));
    }

    @Test
    public void testOpenCursorsGaugeFollowsTheSupplier() {
        FuseMetrics.bindOpenCursors(() -> 3);
        Assert.assertEquals(3.0, FuseMetrics.registry().get(FuseMetrics.OPEN_CURSORS).gauge().value(), 0);
        FuseMetrics.bindOpenCursors(() -> 0);
        Assert.assertEquals(0.0, FuseMetrics.registry().get(FuseMetrics.OPEN_CURSORS).gauge().value(), 0);
    }

    @Test
    public void testJvmHeapIsScraped() {
        //Micrometer's JVM memory binder: one gauge per pool, area="heap" for the heap pools
        double used = FuseMetrics.registry().get("jvm.memory.used").tag("area", "heap").gauges().stream()
                .mapToDouble(g -> g.value()).sum();
        Assert.assertTrue("used " + used, used > 0);
        String text = scrape();
        Assert.assertTrue(text, text.contains("jvm_memory_used_bytes{area=\"heap\""));
        Assert.assertTrue(text, text.contains("jvm_memory_max_bytes{area=\"heap\""));
    }

    @Test
    public void testRequestsInFlightGaugeFollowsTheSupplier() {
        FuseMetrics.bindRequestsInFlight(() -> 4);
        Assert.assertEquals(4.0, FuseMetrics.registry().get(FuseMetrics.REQUESTS_IN_FLIGHT).gauge().value(), 0);
        Assert.assertTrue(scrape().contains("fuse_requests_in_flight 4.0"));
        FuseMetrics.bindRequestsInFlight(() -> 0);
    }

    @Test
    public void testCpuGaugesAreScraped() {
        String text = scrape();
        Assert.assertTrue(text, text.contains("process_cpu_usage "));
        Assert.assertTrue(text, text.contains("system_cpu_usage "));
        Assert.assertTrue(text, text.contains("system_cpu_count "));
    }

    @Test
    public void testQueryLatencyP50IsTheMedianOfRecentQueries() {
        for (int i = 0; i < 101; i++) {
            FuseMetrics.recordQuery("p50test", 200_000_000L);
        }
        double p50 = FuseMetrics.registry().get(FuseMetrics.QUERY_LATENCY_P50).gauge().value();
        //Micrometer's percentile is an estimate (percentile precision 1)
        Assert.assertTrue("p50 " + p50, p50 > 0.15 && p50 < 0.25);
        Assert.assertTrue(scrape().contains("# TYPE fuse_query_latency_p50_seconds gauge"));
    }

    @Test
    public void testExistingNamesAndTextFormatAreUnchanged() {
        FuseMetrics.recordQuery("formattest", 1_000_000);
        String text = scrape();
        Assert.assertTrue(text, text.contains("# TYPE fuse_query_latency_seconds histogram"));
        Assert.assertTrue(text, text.contains("fuse_query_latency_seconds_bucket{language=\"formattest\",le=\""));
        Assert.assertTrue(text, text.contains("fuse_query_latency_seconds_sum{language=\"formattest\"}"));
        Assert.assertTrue(text, text.contains("# TYPE fuse_cursors_open gauge"));
        //the p50 window is a separate registry: the per-language timer publishes no quantile series
        Assert.assertFalse(text, text.contains("fuse_query_latency_seconds{"));
        Assert.assertFalse(text, text.contains("quantile="));
    }

    @Test
    public void testLoadReportHasEveryGauge() {
        FuseMetrics.bindRequestsInFlight(() -> 2);
        FuseMetrics.bindOpenCursors(() -> 5);
        java.util.Map<String, Object> load = FuseMetrics.loadReport();
        FuseMetrics.bindRequestsInFlight(() -> 0);
        FuseMetrics.bindOpenCursors(() -> 0);
        //the CPU keys are there only when the JVM measures them (HotSpot does)
        Assert.assertTrue(load.keySet().toString(), load.keySet().containsAll(java.util.Arrays.asList("requestsInFlight",
                "cursorsOpen", "processCpu", "systemCpu", "heapUsedBytes", "heapMaxBytes", "queryLatencyP50Seconds")));
        Assert.assertEquals(2L, load.get("requestsInFlight"));
        Assert.assertEquals(5L, load.get("cursorsOpen"));
        long used = (Long) load.get("heapUsedBytes");
        long max = (Long) load.get("heapMaxBytes");
        Assert.assertTrue(used + " / " + max, used > 0 && max >= used);
        Assert.assertTrue(load.get("processCpu") instanceof Double);
        Assert.assertTrue(load.get("queryLatencyP50Seconds") instanceof Double);
    }

    @Test
    public void testPlannerCacheHitsAndMisses() {
        Cache<String, String> cache = Caffeine.newBuilder().recordStats().build();
        FuseMetrics.bindPlannerCache(cache);
        cache.get("a", k -> "1");
        cache.getIfPresent("a");
        cache.getIfPresent("a");
        cache.getIfPresent("b");
        double hits = FuseMetrics.registry().get("fuse_planner_cache_gets").tag("result", "hit").functionCounter().count();
        double misses = FuseMetrics.registry().get("fuse_planner_cache_gets").tag("result", "miss").functionCounter().count();
        Assert.assertEquals(2.0, hits, 0);
        Assert.assertEquals(2.0, misses, 0);
    }

    @Test
    public void testMicrometerIsNotInTheVulnerableRange() {
        // Dependabot #101 (GHSA-g3pr-3p32-fp23): no patched 1.13.x or 1.14.x exists; 1.15.12 and 1.16.6 are the fixes.
        // The jar manifest carries the resolved version, so a dropped pin in the root pom fails here.
        String version = io.micrometer.core.instrument.MeterRegistry.class.getPackage().getImplementationVersion();
        Assert.assertNotNull("micrometer-core jar has no Implementation-Version", version);
        String[] parts = version.split("[.-]");
        int minor = Integer.parseInt(parts[1]);
        int patch = Integer.parseInt(parts[2]);
        boolean patched = (minor == 15 && patch >= 12) || (minor == 16 && patch >= 6) || minor > 16;
        Assert.assertTrue("micrometer-core " + version + " is in the range of GHSA-g3pr-3p32-fp23", patched);
    }
}
