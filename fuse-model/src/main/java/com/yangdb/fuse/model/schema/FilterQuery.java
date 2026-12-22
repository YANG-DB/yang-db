package com.yangdb.fuse.model.schema;

/*-
 * #%L
 * fuse-model
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import java.util.*;

/**
 * The {@code query} of a {@code Filter} entity (ROADMAP F51.1, docs/revival/F51_1_FILTER_ENTITIES.md): one OpenSearch
 * query object, in document field names, that the engine ANDs (in filter context) into every search of the entity.
 * <p>
 * Only pure document predicates are allowed: {@code term}, {@code terms} (values only), {@code range},
 * {@code exists}, {@code match}, {@code match_phrase} and {@code bool} over them. Everything else ({@code regexp},
 * {@code wildcard}, scripts, a {@code terms} lookup into another index, ...) is refused, so the set of documents is
 * decided by the document alone and stays cheap to evaluate. The same check serves F51.2 and F51.3 later.
 */
public final class FilterQuery {
    public static final List<String> ALLOWED = Collections.unmodifiableList(Arrays.asList(
            "bool", "term", "terms", "range", "exists", "match", "match_phrase"));
    private static final Set<String> BOOL_KEYS = new HashSet<>(Arrays.asList(
            "filter", "must", "must_not", "should", "minimum_should_match", "boost", "_name"));
    private static final Set<String> OCCURRENCES = new HashSet<>(Arrays.asList("filter", "must", "must_not", "should"));
    /** clause options that are not field names */
    private static final Set<String> OPTIONS = new HashSet<>(Arrays.asList("boost", "_name"));

    private FilterQuery() {
    }

    /**
     * checks a fragment against the allow-list
     *
     * @return the document fields it names, in order
     * @throws IllegalArgumentException naming the clause or the shape that is refused
     */
    public static List<String> fields(Object query) {
        List<String> fields = new ArrayList<>();
        walk(query, "query", fields);
        return fields;
    }

    @SuppressWarnings("unchecked")
    private static void walk(Object query, String path, List<String> fields) {
        if (!(query instanceof Map) || ((Map<?, ?>) query).size() != 1) {
            throw new IllegalArgumentException(path + " must be one query object, such as {\"term\": {\"field\": value}}");
        }
        Map.Entry<String, Object> clause = ((Map<String, Object>) query).entrySet().iterator().next();
        String name = clause.getKey();
        Object body = clause.getValue();
        String at = path + "." + name;
        if (!ALLOWED.contains(name)) {
            throw new IllegalArgumentException("clause \"" + name + "\" at " + path + " is not allowed in a filter query; allowed: "
                    + String.join(", ", ALLOWED));
        }
        if (!(body instanceof Map) || ((Map<?, ?>) body).isEmpty()) {
            throw new IllegalArgumentException(at + " must be an object");
        }
        Map<String, Object> map = (Map<String, Object>) body;
        switch (name) {
            case "bool":
                int before = fields.size();
                for (Map.Entry<String, Object> entry : map.entrySet()) {
                    if (!BOOL_KEYS.contains(entry.getKey())) {
                        throw new IllegalArgumentException(at + " has \"" + entry.getKey() + "\"; a bool takes " + BOOL_KEYS);
                    }
                    if (!OCCURRENCES.contains(entry.getKey())) {
                        continue;
                    }
                    Object occurrence = entry.getValue();
                    List<Object> clauses = occurrence instanceof List ? (List<Object>) occurrence : Collections.singletonList(occurrence);
                    for (int i = 0; i < clauses.size(); i++) {
                        walk(clauses.get(i), at + "." + entry.getKey() + "[" + i + "]", fields);
                    }
                }
                if (fields.size() == before) {
                    // no clause: it matches every document, and the Filter entity would be its whole base
                    throw new IllegalArgumentException(at + " has no clause; a bool needs filter, must, must_not or should clauses");
                }
                return;
            case "exists":
                Object field = map.get("field");
                if (!(field instanceof String) || ((String) field).isEmpty()) {
                    throw new IllegalArgumentException(at + " needs \"field\": the document field that must exist");
                }
                fields.add((String) field);
                return;
            default:
                List<String> named = new ArrayList<>();
                for (Map.Entry<String, Object> entry : map.entrySet()) {
                    if (OPTIONS.contains(entry.getKey())) {
                        continue;
                    }
                    named.add(entry.getKey());
                    if (name.equals("terms") && !(entry.getValue() instanceof List)) {
                        throw new IllegalArgumentException(at + "." + entry.getKey()
                                + " must be a list of values (a terms lookup into another index is not allowed)");
                    }
                    if (name.equals("range") && !(entry.getValue() instanceof Map)) {
                        throw new IllegalArgumentException(at + "." + entry.getKey() + " must be an object of bounds (gte, lt, ...)");
                    }
                }
                if (named.size() != 1) {
                    throw new IllegalArgumentException(at + " must name exactly one document field");
                }
                fields.addAll(named);
        }
    }
}
