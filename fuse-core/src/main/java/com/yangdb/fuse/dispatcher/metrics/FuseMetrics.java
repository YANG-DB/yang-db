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
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.LinkedHashMap;
import java.util.Map;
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
    public static final String REQUESTS_IN_FLIGHT = "fuse_requests_in_flight";
    /** scraped as fuse_query_latency_p50_seconds */
    public static final String QUERY_LATENCY_P50 = "fuse_query_latency_p50";

    private static final PrometheusMeterRegistry REGISTRY = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    /**
     * every query language together, over Micrometer's percentile window (2 minutes by default), for the p50 gauge;
     * kept out of the scraped registry so the per-language timer's text stays as it is
     */
    private static final Timer RECENT_QUERIES = Timer.builder("recent_queries").publishPercentiles(0.5)
            .register(new SimpleMeterRegistry());
    private static volatile LongSupplier openCursors = () -> 0L;
    private static volatile LongSupplier requestsInFlight = () -> 0L;

    static {
        Gauge.builder(OPEN_CURSORS, () -> openCursors.getAsLong())
                .description("Cursors currently open in the resource store").register(REGISTRY);
        //the JVM's memory pools (jvm_memory_used_bytes, jvm_memory_max_bytes; area="heap" sums to the heap)
        new JvmMemoryMetrics().bindTo(REGISTRY);
        //process_cpu_usage, system_cpu_usage (0-1), system_cpu_count, system_load_average_1m
        new ProcessorMetrics().bindTo(REGISTRY);
        Gauge.builder(REQUESTS_IN_FLIGHT, () -> requestsInFlight.getAsLong())
                .description("HTTP requests the engine is serving now").register(REGISTRY);
        Gauge.builder(QUERY_LATENCY_P50, FuseMetrics::queryLatencyP50Seconds).baseUnit("seconds")
                .description("Median query latency, all languages, over the last 2 minutes (0 with no query)")
                .register(REGISTRY);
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

    /** the latest binding wins (one per process in production) */
    public static void bindRequestsInFlight(LongSupplier supplier) {
        requestsInFlight = supplier;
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
        RECENT_QUERIES.record(nanos, TimeUnit.NANOSECONDS);
    }

    static double queryLatencyP50Seconds() {
        return RECENT_QUERIES.takeSnapshot().percentileValues()[0].value(TimeUnit.SECONDS);
    }

    /** the load gauges of this node in one map, read now, for the node heartbeat ({@code fuse_node_info}) */
    public static Map<String, Object> loadReport() {
        Map<String, Object> load = new LinkedHashMap<>();
        load.put("requestsInFlight", requestsInFlight.getAsLong());
        load.put("cursorsOpen", openCursors.getAsLong());
        putCpu(load, "processCpu", "process.cpu.usage");
        putCpu(load, "systemCpu", "system.cpu.usage");
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        load.put("heapUsedBytes", heap.getUsed());
        load.put("heapMaxBytes", heap.getMax());
        load.put("queryLatencyP50Seconds", queryLatencyP50Seconds());
        return load;
    }

    /**
     * ProcessorMetrics registers a CPU gauge only when the JVM's OS bean has it, and the gauge is NaN while the value
     * is not available: the key is left out then (a NaN would not index as a number)
     */
    private static void putCpu(Map<String, Object> load, String key, String meter) {
        Gauge gauge = REGISTRY.find(meter).gauge();
        if (gauge != null && Double.isFinite(gauge.value())) {
            load.put(key, gauge.value());
        }
    }
}
