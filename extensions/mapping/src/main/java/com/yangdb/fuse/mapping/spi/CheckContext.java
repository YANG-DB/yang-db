package com.yangdb.fuse.mapping.spi;

/*-
 * #%L
 * fuse-extension-mapping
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

import com.yangdb.fuse.mapping.api.SuggestSettings;
import com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;
import java.util.stream.Collectors;

/**
 * What a check works with: the pair being checked, the data (with cached mappings, counts and statistics), the
 * thresholds, and helpers that read the index provider the way the engine does: a type's indices, its id field, the
 * fields it reads.
 */
public class CheckContext {
    public static final String EVENT = "Event", DERIVED = "Derived", FIELD = "Field";

    private final Ontology ontology;
    private final IndexProvider indexProvider;
    private final EvidenceSource evidence;
    private final SuggestSettings settings;
    private final Map<String, List<String>> resolved = new HashMap<>();
    private final Map<String, Map<String, FieldInfo>> fields = new HashMap<>();
    private final Map<String, Long> counts = new HashMap<>();
    private final Map<String, Map<String, FieldStats>> stats = new HashMap<>();
    private String check = "";

    public CheckContext(Ontology ontology, IndexProvider indexProvider, EvidenceSource evidence, SuggestSettings settings) {
        this.ontology = ontology;
        this.indexProvider = indexProvider;
        this.evidence = evidence;
        this.settings = settings;
    }

    public Ontology ontology() {
        return ontology;
    }

    public IndexProvider indexProvider() {
        return indexProvider;
    }

    public EvidenceSource evidence() {
        return evidence;
    }

    public SuggestSettings settings() {
        return settings;
    }

    /** set by the engine before each check runs; findings made with {@link #finding} carry it */
    public void currentCheck(String check) {
        this.check = check;
    }

    public CheckResult finding(CheckResult.Severity severity, String element, String message) {
        return new CheckResult(check, severity, element, message);
    }

    // ---------------------------------------------------------------- the index provider, read as the engine reads it

    public static String mapping(Entity e) {
        return e.getMapping() == null ? "" : e.getMapping();
    }

    public static String mapping(Relation r) {
        return r.getMapping() == null ? "" : r.getMapping();
    }

    public static String idField(Entity e) {
        Object v = e.getAdditionalProperties().get("idField");
        return v == null ? null : v.toString();
    }

    public static String targetIdField(Relation r) {
        Object v = r.getAdditionalProperties().get("targetIdField");
        return v == null ? null : v.toString();
    }

    /** an Event entity's renamed properties: property -> field */
    @SuppressWarnings("unchecked")
    public static Map<String, String> renamed(Entity e) {
        Object v = e.getAdditionalProperties().get("fields");
        Map<String, String> out = new LinkedHashMap<>();
        if (v instanceof Map) ((Map<Object, Object>) v).forEach((k, f) -> out.put(String.valueOf(k), String.valueOf(f)));
        return out;
    }

    /** the index names (or patterns) of a type: its values, or for a time partition its values in the index format */
    public static List<String> indexNames(String partition, com.yangdb.fuse.model.schema.Props props) {
        if (props == null || props.getValues() == null) return Collections.emptyList();
        if ("time".equals(partition) && props.getIndexFormat() != null) {
            return props.getValues().stream().map(v -> String.format(props.getIndexFormat(), v)).collect(Collectors.toList());
        }
        return new ArrayList<>(props.getValues());
    }

    /** the indices a type's names and patterns resolve to, now (cached) */
    public List<String> resolve(List<String> names) {
        String key = String.join(",", names);
        return resolved.computeIfAbsent(key, k -> names.isEmpty() ? Collections.emptyList() : evidence.resolve(names));
    }

    /** the fields of an index (cached) */
    public Map<String, FieldInfo> fields(String index) {
        return fields.computeIfAbsent(index, evidence::fields);
    }

    /** the documents of one or more indices, joined by commas (cached) */
    public long count(String indices) {
        return counts.computeIfAbsent(indices, evidence::count);
    }

    /** distinct values and presence of the given fields over the indices (cached per field) */
    public FieldStats stats(String indices, String field) {
        Map<String, FieldStats> m = stats.computeIfAbsent(indices, i -> new HashMap<>());
        return m.computeIfAbsent(field, f -> evidence.stats(indices, Collections.singletonList(f)).get(f));
    }

    /** the ontology's property names of a type */
    public List<String> ontologyProperties(String type) {
        return ontology.getEntityTypes().stream().filter(e -> e.geteType().equals(type)).findFirst()
                .map(e -> e.getProperties()).orElse(Collections.emptyList());
    }

    /** the indices an entity reads, now */
    public List<String> indicesOf(Entity e) {
        return resolve(indexNames(e.getPartition(), e.getProps()));
    }

    /** the indices a relationship reads, now */
    public List<String> indicesOf(Relation r) {
        return resolve(indexNames(r.getPartition(), r.getProps()));
    }

    /** the field an entity's property is read from: its rename, or the property's own name */
    public static String fieldOf(Entity e, String property) {
        return renamed(e).getOrDefault(property, property);
    }

    /** the source types of a relationship's pairs (one relationship may come from several types' indices) */
    public List<String> sources(String relationType) {
        return ontology.getRelationshipTypes().stream().filter(r -> r.getrType().equals(relationType))
                .flatMap(r -> r.getePairs().stream()).map(p -> p.geteTypeA()).distinct().collect(Collectors.toList());
    }

    /** a relationship's two entity types, from the ontology: {eTypeA, eTypeB} of its first pair, or null */
    public String[] ends(String relationType) {
        return ontology.getRelationshipTypes().stream().filter(r -> r.getrType().equals(relationType))
                .flatMap(r -> r.getePairs().stream()).findFirst()
                .map(p -> new String[]{p.geteTypeA(), p.geteTypeB()}).orElse(null);
    }

    /**
     * How many vertices an entity type has: an Event's or an indexed type's documents, a Derived entity's distinct
     * values (the most any relationship to it sees); -1 when it can't be told (no index, or a field that can't be
     * aggregated).
     */
    public long size(Entity e) {
        if (DERIVED.equals(mapping(e))) {
            long best = -1;
            for (Relation r : fieldRelationsTo(e.getType())) {
                String field = targetIdField(r);
                List<String> indices = indicesOf(r);
                if (field == null || indices.isEmpty() || !aggregatableEverywhere(indices, field)) continue;
                FieldStats st = stats(String.join(",", indices), field);
                if (st != null) best = Math.max(best, st.distinct);
            }
            return best;
        }
        List<String> indices = indicesOf(e);
        return indices.isEmpty() ? -1 : count(String.join(",", indices));
    }

    /** the field exists and can be aggregated in every one of the indices */
    public boolean aggregatableEverywhere(List<String> indices, String field) {
        return indices.stream().allMatch(i -> {
            FieldInfo f = fields(i).get(field);
            return f != null && f.isAggregatable();
        });
    }

    /** the Field relationships whose target is this entity */
    public List<Relation> fieldRelationsTo(String entityType) {
        Set<String> into = ontology.getRelationshipTypes().stream()
                .filter(r -> r.getePairs().stream().anyMatch(p -> p.geteTypeB().equals(entityType)))
                .map(r -> r.getrType()).collect(Collectors.toSet());
        return indexProvider.getRelations().stream().filter(r -> FIELD.equals(mapping(r)) && into.contains(r.getType()))
                .collect(Collectors.toList());
    }
}
