package com.yangdb.fuse.mapping.evidence;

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

import com.yangdb.fuse.mapping.spi.*;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Evidence from documents held in memory, computed the way OpenSearch's aggregations compute it (exactly, without
 * cardinality's approximation). For tests, and for trying rules offline on a sample. Field types are given, or
 * inferred from the values (strings are keyword, as dynamic mapping's {@code .keyword} would be searched).
 */
public class InMemoryEvidenceSource implements EvidenceSource {
    private final Map<String, Index> indices = new LinkedHashMap<>();

    public InMemoryEvidenceSource index(String name, List<Map<String, Object>> documents) {
        return index(name, documents, Collections.emptyMap());
    }

    /** an index; {@code types} gives field types by path (keyword, text, long, date, geo_point, nested, …) */
    public InMemoryEvidenceSource index(String name, List<Map<String, Object>> documents, Map<String, String> types) {
        return index(name, documents, types, false);
    }

    /**
     * An index whose mapping is exactly {@code types} ({@code dynamic: false}): fields not listed stay in the
     * documents but are not searchable, as in OpenSearch
     */
    public InMemoryEvidenceSource mapped(String name, List<Map<String, Object>> documents, Map<String, String> types) {
        return index(name, documents, types, true);
    }

    private InMemoryEvidenceSource index(String name, List<Map<String, Object>> documents, Map<String, String> types, boolean strict) {
        Map<String, FieldInfo> fields = new TreeMap<>();
        if (!strict) for (Map<String, Object> d : documents) infer(d, "", null, types, fields);
        types.forEach((path, type) -> fields.putIfAbsent(path, new FieldInfo(path, type, nestedParent(path, types))));
        indices.put(name, new Index(fields, documents));
        return this;
    }

    /** marks a field {@code doc_values: false}, as a mapping can: it is no longer aggregatable */
    public InMemoryEvidenceSource noDocValues(String index, String field) {
        FieldInfo f = get(index).fields.get(field);
        if (f != null) f.withoutDocValues();
        return this;
    }

    @Override
    public List<String> resolve(Collection<String> patterns) {
        Set<String> out = new TreeSet<>();
        for (String p : patterns) {
            for (String part : p.split(",")) {
                Pattern glob = Pattern.compile(Pattern.quote(part.trim()).replace("*", "\\E.*\\Q"));
                indices.keySet().stream().filter(i -> !i.startsWith(".") && glob.matcher(i).matches()).forEach(out::add);
            }
        }
        return new ArrayList<>(out);
    }

    @Override
    public Map<String, FieldInfo> fields(String index) {
        Map<String, FieldInfo> out = new TreeMap<>();
        for (String i : index.split(",")) out.putAll(get(i).fields);
        return out;
    }

    @Override
    public long count(String index) {
        return docs(index).size();
    }

    @Override
    public Map<String, FieldStats> stats(String index, Collection<String> fields) {
        Map<String, FieldStats> out = new LinkedHashMap<>();
        List<Map<String, Object>> docs = docs(index);
        for (String f : fields) {
            Set<String> distinct = new HashSet<>();
            long present = 0;
            for (Map<String, Object> d : docs) {
                List<String> v = values(d, f);
                if (!v.isEmpty()) present++;
                distinct.addAll(v);
            }
            out.put(f, new FieldStats(distinct.size(), present));
        }
        return out;
    }

    @Override
    public List<Bucket> terms(String index, String field, int size, Map<String, Object> filters) {
        Map<String, Long> counts = new HashMap<>();
        for (Map<String, Object> d : filtered(index, filters)) {
            for (String v : new HashSet<>(values(d, field))) counts.merge(v, 1L, Long::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(size).map(e -> new Bucket(e.getKey(), e.getValue())).collect(Collectors.toList());
    }

    @Override
    public long distinctMatching(String index, String field, Collection<?> values) {
        Set<String> wanted = values.stream().map(String::valueOf).collect(Collectors.toSet());
        Set<String> found = new HashSet<>();
        for (Map<String, Object> d : docs(index)) {
            for (String v : values(d, field)) if (wanted.contains(v)) found.add(v);
        }
        return found.size();
    }

    @Override
    public Map<String, Double> determined(String index, String key, Collection<String> candidates, int buckets) {
        List<Bucket> top = terms(index, key, buckets, Collections.emptyMap()).stream().filter(b -> b.count >= 2).collect(Collectors.toList());
        Map<String, Double> out = new LinkedHashMap<>();
        if (top.isEmpty()) {
            candidates.forEach(c -> out.put(c, 0.0));
            return out;
        }
        Map<String, List<Map<String, Object>>> byKey = new HashMap<>();
        Set<String> keys = top.stream().map(Bucket::keyAsString).collect(Collectors.toSet());
        for (Map<String, Object> d : docs(index)) {
            for (String k : values(d, key)) if (keys.contains(k)) byKey.computeIfAbsent(k, x -> new ArrayList<>()).add(d);
        }
        for (String c : candidates) {
            long ok = byKey.values().stream().filter(ds -> ds.stream().flatMap(d -> values(d, c).stream()).distinct().count() <= 1).count();
            out.put(c, (double) ok / top.size());
        }
        return out;
    }

    @Override
    public List<Bucket> pairs(String index, String first, String second, int size, Map<String, Object> filters) {
        Map<List<String>, Long> counts = new HashMap<>();
        for (Map<String, Object> d : filtered(index, filters)) {
            for (String a : values(d, first)) for (String b : values(d, second)) counts.merge(Arrays.asList(a, b), 1L, Long::sum);
        }
        return counts.entrySet().stream().sorted(Map.Entry.<List<String>, Long>comparingByValue().reversed())
                .limit(size).map(e -> new Bucket(e.getKey().get(0), e.getKey().get(1), e.getValue())).collect(Collectors.toList());
    }

    // ---------------------------------------------------------------- documents

    private Index get(String name) {
        Index i = indices.get(name);
        if (i == null) throw new IllegalArgumentException("no such index: " + name);
        return i;
    }

    private List<Map<String, Object>> docs(String index) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String i : index.split(",")) out.addAll(get(i).documents);
        return out;
    }

    private List<Map<String, Object>> filtered(String index, Map<String, Object> filters) {
        return docs(index).stream().filter(d -> filters.entrySet().stream()
                .allMatch(f -> values(d, f.getKey()).contains(String.valueOf(f.getValue())))).collect(Collectors.toList());
    }

    /** the field's values in a document, as strings, empty strings and nulls left out (as aggregations do) */
    @SuppressWarnings("unchecked")
    static List<String> values(Map<String, Object> doc, String path) {
        List<Object> current = Collections.singletonList(doc);
        String[] parts = path.split("\\.");
        for (int i = 0; i < parts.length; i++) {
            List<Object> next = new ArrayList<>();
            for (Object o : current) {
                if (o instanceof Map) {
                    Object v = ((Map<String, Object>) o).get(parts[i]);
                    if (v instanceof List) next.addAll((List<Object>) v);
                    else if (v != null) next.add(v);
                } else if (i == parts.length - 1) {
                    next.add(o);   // a multi-field (name.keyword): the parent's value, as OpenSearch indexes it
                }
            }
            current = next;
        }
        return current.stream().filter(v -> !(v instanceof Map)).map(String::valueOf).filter(v -> !v.isEmpty()).collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    private static void infer(Map<String, Object> doc, String prefix, String nestedIn, Map<String, String> types, Map<String, FieldInfo> out) {
        for (Map.Entry<String, Object> e : doc.entrySet()) {
            String path = prefix + e.getKey();
            Object v = e.getValue() instanceof List && !((List<Object>) e.getValue()).isEmpty() ? ((List<Object>) e.getValue()).get(0) : e.getValue();
            String given = types.get(path);
            if (v instanceof Map && !"geo_point".equals(given)) {
                boolean nested = "nested".equals(given);
                out.putIfAbsent(path, new FieldInfo(path, nested ? "nested" : "object", nestedIn));
                infer((Map<String, Object>) v, path + ".", nested ? path : nestedIn, types, out);
            } else if (v != null) {
                String type = given != null ? given : v instanceof Boolean ? "boolean" : v instanceof Integer || v instanceof Long ? "long"
                        : v instanceof Number ? "double" : "keyword";
                out.putIfAbsent(path, new FieldInfo(path, type, nestedIn));
            }
        }
    }

    private static String nestedParent(String path, Map<String, String> types) {
        String best = null;
        for (Map.Entry<String, String> t : types.entrySet()) {
            if ("nested".equals(t.getValue()) && path.startsWith(t.getKey() + ".") && (best == null || t.getKey().length() > best.length())) {
                best = t.getKey();
            }
        }
        return best;
    }

    private static final class Index {
        final Map<String, FieldInfo> fields;
        final List<Map<String, Object>> documents;

        Index(Map<String, FieldInfo> fields, List<Map<String, Object>> documents) {
            this.fields = fields;
            this.documents = documents;
        }
    }
}
