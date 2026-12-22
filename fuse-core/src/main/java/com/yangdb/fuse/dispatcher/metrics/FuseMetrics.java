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
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * F15: the process-wide Micrometer registry behind {@code GET /fuse/metrics} (Prometheus text format).
 * A holder, so modules that don't depend on the service (the planner, the resource store) can publish a meter.
 */
public final class FuseMetrics {
    public static final String QUERY_LATENCY = "fuse_query_latency";
    public static final String OPEN_CURSORS = "fuse_cursors_open";
    public static final String PLANNER_CACHE = "fuse_planner_cache";

    private static final PrometheusMeterRegistry REGISTRY = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private static volatile LongSupplier openCursors = () -> 0L;

    static {
        Gauge.builder(OPEN_CURSORS, () -> openCursors.getAsLong())
                .description("Cursors currently open in the resource store").register(REGISTRY);
        //the JVM's memory pools (jvm_memory_used_bytes, jvm_memory_max_bytes; area="heap" sums to the heap)
        new JvmMemoryMetrics().bindTo(REGISTRY);
    }

    private FuseMetrics() {
    }

    public static PrometheusMeterRegistry registry() {
        return REGISTRY;
    }

    /** the latest store wins (one per process in production) */
    public static void bindOpenCursors(LongSupplier supplier) {
        openCursors = supplier;
    }

    /** exposes fuse_planner_cache_* (hit/miss counts, size, evictions); the cache must be built with recordStats() */
    public static void bindPlannerCache(Cache<?, ?> cache) {
        FunctionCounter.builder(PLANNER_CACHE + "_gets", cache, c -> c.stats().hitCount()).tag("result", "hit")
                .description("Planner cost cache lookups").register(REGISTRY);
        FunctionCounter.builder(PLANNER_CACHE + "_gets", cache, c -> c.stats().missCount()).tag("result", "miss")
                .description("Planner cost cache lookups").register(REGISTRY);
        Gauge.builder(PLANNER_CACHE + "_hit_rate", cache, c -> c.stats().hitRate())
                .description("Planner cost cache hit rate (0-1)").register(REGISTRY);
        Gauge.builder(PLANNER_CACHE + "_size", cache, c -> c.estimatedSize()).register(REGISTRY);
    }

    /** one timer per query language, tagged language */
    public static void recordQuery(String language, long nanos) {
        Timer.builder(QUERY_LATENCY).description("Query request latency per language").tag("language", language)
                .publishPercentileHistogram().register(REGISTRY).record(nanos, TimeUnit.NANOSECONDS);
    }
}
