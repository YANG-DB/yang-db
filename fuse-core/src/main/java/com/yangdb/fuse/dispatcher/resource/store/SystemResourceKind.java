package com.yangdb.fuse.dispatcher.resource.store;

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

import org.opensearch.index.query.QueryBuilder;
import org.opensearch.index.query.QueryBuilders;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tells apart the kinds of resource documents YANG-DB keeps in its system indices
 * ({@code fuse_system}: stored queries, {@code fuse_node_info}: node status reports).
 * <p>
 * Up to OpenSearch 1.3 these documents were written under the mapping type {@code "resource"}, and reads were
 * restricted to that type. OpenSearch 2.x removes mapping types, so the kind is now an explicit keyword field
 * ({@link #FIELD}) that every write sets and every read filters on.
 * <p>
 * Compatibility: documents written by a 1.3-era YANG-DB have no {@link #FIELD}. They were all of the single kind
 * their index holds, so a document <b>without</b> the field matches every kind ({@link #filter}, {@link #matches}).
 * An in-place upgrade therefore needs no reindex of the system indices.
 */
public final class SystemResourceKind {
    /**
     * the discriminator field
     */
    public static final String FIELD = "kind";
    /**
     * a stored query resource (index {@code fuse_system})
     */
    public static final String QUERY = "query";
    /**
     * a node status report (index {@code fuse_node_info})
     */
    public static final String NODE = "node";
    /**
     * a cursor definition: its request and state (index {@code fuse_system}, F35.1)
     */
    public static final String CURSOR = "cursor";
    /**
     * a finished result page: its rows, as returned (index {@code fuse_system}, F35.2)
     */
    public static final String PAGE = "page";
    /**
     * an API key: its name, role and the SHA-256 of its secret, never the secret (index {@code fuse_system}, F1a)
     */
    public static final String API_KEY = "api_key";
    /**
     * the principal that created a query or cursor document (F1a records it; F14 will enforce it)
     */
    public static final String OWNER = "owner";
    /**
     * when a saved page may be deleted (epoch millis); pages of stored queries carry none and don't expire (F35.2).
     * Query and cursor documents carry it too from F35.3a, so the clean-up deletes them with their pages.
     */
    public static final String EXPIRES_AT = "expiresAt";
    /**
     * the engine task (an id drawn when the engine starts) that holds a cursor's iterator (F35.3a)
     */
    public static final String ENGINE = "engine";
    /**
     * when the engine task holding a cursor was last heard of (epoch millis, F35.3a)
     */
    public static final String HEARTBEAT = "heartbeat";
    /**
     * version of the {@code fuse_system} mapping, kept in the index mapping's {@code _meta}:
     * 1 = kind only (0.14), 2 = adds the query, cursor and plan fields of F35.1, 3 = adds the page fields of F35.2,
     * 4 = adds the API key fields and the owner of F1a, 5 = adds a cursor's engine and heartbeat (F35.3a),
     * 6 = adds a cursor's position (F35.3b), 7 = adds the first row of a projection's cursor (F35.3b)
     */
    public static final int MAPPING_VERSION = 7;
    public static final String MAPPING_VERSION_FIELD = "fuse_system_mapping_version";

    private SystemResourceKind() {
    }

    /**
     * query that keeps documents of the given kind, plus legacy (pre-2.x) documents that carry no kind
     */
    public static QueryBuilder filter(String kind) {
        return QueryBuilders.boolQuery()
                .should(QueryBuilders.termQuery(FIELD, kind))
                .should(QueryBuilders.boolQuery().mustNot(QueryBuilders.existsQuery(FIELD)))
                .minimumShouldMatch(1);
    }

    /**
     * true when a fetched document source is of the given kind (or is a legacy document with no kind)
     */
    public static boolean matches(Map<String, Object> source, String kind) {
        if (source == null) return false;
        Object value = source.get(FIELD);
        return value == null || kind.equals(value.toString());
    }

    /**
     * true only when the document carries exactly this kind (legacy documents without a kind do not match); used for
     * the kinds that never existed before 0.16 (cursors)
     */
    public static boolean isExactly(Map<String, Object> source, String kind) {
        return source != null && source.get(FIELD) != null && kind.equals(source.get(FIELD).toString());
    }

    /**
     * mapping for a newly created system index (version {@link #MAPPING_VERSION}): the kind and the ids are exact-match
     * keywords; the large JSON strings (request, query, asg, plan) are kept in the source only, not indexed
     */
    public static Map<String, Object> mapping() {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String field : new String[]{FIELD, "queryId", "cursorId", "pageId", "state", "storageType",
                OWNER, "role", "createdBy", ENGINE})
            properties.put(field, keyword(true));
        for (String field : new String[]{"request", "query", "asg", "plan", "data", "dataType", "secretHash",
                "pointInTime", "pagesReturned"})
            properties.put(field, keyword(false));
        for (String field : new String[]{EXPIRES_AT, "created", "expires", "revoked", "lastUsed", HEARTBEAT,
                "queryCreated", "rowsDigest", "firstRow"})
            properties.put(field, Collections.singletonMap("type", "long"));
        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("_meta", Collections.singletonMap(MAPPING_VERSION_FIELD, MAPPING_VERSION));
        mapping.put("properties", properties);
        return mapping;
    }

    private static Map<String, Object> keyword(boolean indexed) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", "keyword");
        if (!indexed) {
            field.put("index", false);
            field.put("doc_values", false);
        }
        return field;
    }
}
