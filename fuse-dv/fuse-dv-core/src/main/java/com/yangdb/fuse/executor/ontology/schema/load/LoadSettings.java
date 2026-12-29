package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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

import com.typesafe.config.Config;

/**
 * How a load is sent to OpenSearch (ROADMAP F10a, KNOWN_ISSUES L5; the profile is 7.16).
 * <pre>
 * load.bulk.maxRows       rows per bulk request             (default 10000)
 * load.bulk.maxMb         megabytes of source per request   (default 5)
 * load.bulk.retries       retries of a 429 / rejected_execution_exception (default 5)
 * load.bulk.backoffMs     first wait; doubles each retry    (default 200)
 * load.bulk.inFlight      bulks one load has in flight, 1 to 8 (default 1: each is answered before the next row is read)
 * load.profile.enabled    refresh off + no replicas during a load, restored after (default true)
 * load.profile.forceMerge force merge the loaded indices to one segment after a load (default false)
 * </pre>
 * The defaults are conservative starting points, not measured limits: they keep a bulk well under the default indexing
 * pressure (10% of the heap) of the 512 MB quickstart node.
 */
public class LoadSettings {
    public static final int DEFAULT_MAX_ROWS = 10_000;
    public static final int DEFAULT_MAX_MB = 5;
    public static final int DEFAULT_RETRIES = 5;
    public static final long DEFAULT_BACKOFF_MS = 200;

    public static final int DEFAULT_IN_FLIGHT = 1;
    /** the REST client opens at most 10 connections to a host: one load leaves 2 for everything else */
    public static final int MAX_IN_FLIGHT = 8;

    public static final LoadSettings DEFAULTS = new LoadSettings(DEFAULT_MAX_ROWS, DEFAULT_MAX_MB * 1024L * 1024L,
            DEFAULT_RETRIES, DEFAULT_BACKOFF_MS, true, false);

    private final int maxRows;
    private final long maxBytes;
    private final int retries;
    private final long backoffMs;
    private final boolean profile;
    private final boolean forceMerge;
    private final int inFlight;

    public LoadSettings(int maxRows, long maxBytes, int retries, long backoffMs, boolean profile, boolean forceMerge) {
        this(maxRows, maxBytes, retries, backoffMs, profile, forceMerge, DEFAULT_IN_FLIGHT);
    }

    /** @param inFlight 1 to {@link #MAX_IN_FLIGHT}, any other number is refused */
    public LoadSettings(int maxRows, long maxBytes, int retries, long backoffMs, boolean profile, boolean forceMerge, int inFlight) {
        if (inFlight < 1 || inFlight > MAX_IN_FLIGHT)
            throw new IllegalArgumentException(String.format("load.bulk.inFlight must be from 1 to %d, not %d", MAX_IN_FLIGHT, inFlight));
        this.maxRows = Math.max(1, maxRows);
        this.maxBytes = Math.max(1, maxBytes);
        this.retries = Math.max(0, retries);
        this.backoffMs = Math.max(0, backoffMs);
        this.profile = profile;
        this.forceMerge = forceMerge;
        this.inFlight = inFlight;
    }

    public static LoadSettings fromConfig(Config conf) {
        return new LoadSettings(
                conf.hasPath("load.bulk.maxRows") ? conf.getInt("load.bulk.maxRows") : DEFAULT_MAX_ROWS,
                (conf.hasPath("load.bulk.maxMb") ? conf.getLong("load.bulk.maxMb") : DEFAULT_MAX_MB) * 1024L * 1024L,
                conf.hasPath("load.bulk.retries") ? conf.getInt("load.bulk.retries") : DEFAULT_RETRIES,
                conf.hasPath("load.bulk.backoffMs") ? conf.getLong("load.bulk.backoffMs") : DEFAULT_BACKOFF_MS,
                !conf.hasPath("load.profile.enabled") || conf.getBoolean("load.profile.enabled"),
                conf.hasPath("load.profile.forceMerge") && conf.getBoolean("load.profile.forceMerge"),
                conf.hasPath("load.bulk.inFlight") ? conf.getInt("load.bulk.inFlight") : DEFAULT_IN_FLIGHT);
    }

    public int maxRows() { return maxRows; }

    public long maxBytes() { return maxBytes; }

    public int retries() { return retries; }

    public long backoffMs() { return backoffMs; }

    public boolean profile() { return profile; }

    public boolean forceMerge() { return forceMerge; }

    public int inFlight() { return inFlight; }
}
