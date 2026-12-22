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
