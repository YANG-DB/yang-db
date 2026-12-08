package com.yangdb.fuse.executor.opensearch;

/*-
 * #%L
 * fuse-dv-core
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


import com.typesafe.config.Config;
import org.opensearch.common.settings.Settings;

/**
 * The settings of the indices YANG-DB creates (ROADMAP 7.15, 7.20). New indices only: shards and codec are static.
 * <pre>
 * opensearch.index.shards           primary shards of an entity or relation index (default 3)
 * opensearch.index.replicas         replicas of every index created                (default 1)
 * opensearch.index.codec            index.codec of entity and relation indices     (default zstd_no_dict)
 * opensearch.index.projection_codec index.codec of saved-results indices           (default zstd)
 * </pre>
 * A codec of {@code ""} sets no {@code index.codec}, so the cluster default applies. k-NN indices never get one
 * (the ZSTD codecs are not allowed on them). The values are read once, when the engine starts
 * ({@link #configure(Config)}).
 */
public class IndexSettings {
    public static final String DEFAULT_ENTITY_CODEC = "zstd_no_dict";
    public static final String DEFAULT_PROJECTION_CODEC = "zstd";
    public static final int DEFAULT_SHARDS = 3;
    public static final int DEFAULT_REPLICAS = 1;
    /** the shards of a saved-results index (not configurable: it is small) */
    public static final int PROJECTION_SHARDS = 1;

    public enum Kind { ENTITY, RELATION, PROJECTION, KNN }

    public static final IndexSettings DEFAULTS =
            new IndexSettings(DEFAULT_SHARDS, DEFAULT_REPLICAS, DEFAULT_ENTITY_CODEC, DEFAULT_PROJECTION_CODEC);

    private static volatile IndexSettings current = DEFAULTS;

    private final int shards;
    private final int replicas;
    private final String codec;
    private final String projectionCodec;

    public IndexSettings(int shards, int replicas, String codec, String projectionCodec) {
        this.shards = Math.max(1, shards);
        this.replicas = Math.max(0, replicas);
        this.codec = codec == null ? "" : codec.trim();
        this.projectionCodec = projectionCodec == null ? "" : projectionCodec.trim();
    }

    public static IndexSettings fromConfig(Config conf) {
        return new IndexSettings(
                conf.hasPath("opensearch.index.shards") ? conf.getInt("opensearch.index.shards") : DEFAULT_SHARDS,
                conf.hasPath("opensearch.index.replicas") ? conf.getInt("opensearch.index.replicas") : DEFAULT_REPLICAS,
                conf.hasPath("opensearch.index.codec") ? conf.getString("opensearch.index.codec") : DEFAULT_ENTITY_CODEC,
                conf.hasPath("opensearch.index.projection_codec") ? conf.getString("opensearch.index.projection_codec") : DEFAULT_PROJECTION_CODEC);
    }

    /** make this configuration the one new indices are created with */
    public static void configure(Config conf) {
        current = fromConfig(conf);
    }

    public static IndexSettings current() {
        return current;
    }

    /** back to the defaults (tests) */
    public static void reset() {
        current = DEFAULTS;
    }

    public int shards() { return shards; }

    public int replicas() { return replicas; }

    /** the {@code index.codec} of this kind of index, or "" for none */
    public String codec(Kind kind) {
        switch (kind) {
            case ENTITY:
            case RELATION:
                return codec;
            case PROJECTION:
                return projectionCodec;
            default:
                return "";
        }
    }

    /** shards, replicas and codec of a new index of this kind */
    public Settings.Builder builder(Kind kind) {
        Settings.Builder builder = Settings.builder()
                .put("index.number_of_shards", kind == Kind.PROJECTION ? PROJECTION_SHARDS : shards)
                .put("index.number_of_replicas", replicas);
        if (!codec(kind).isEmpty()) {
            builder.put("index.codec", codec(kind));
        }
        return builder;
    }
}
