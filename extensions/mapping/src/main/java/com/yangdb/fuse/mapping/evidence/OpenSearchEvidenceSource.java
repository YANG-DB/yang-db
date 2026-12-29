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
import org.opensearch.action.admin.indices.mapping.get.GetMappingsResponse;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.cluster.metadata.MappingMetadata;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.bucket.terms.TermsAggregationBuilder;
import org.opensearch.search.aggregations.metrics.Cardinality;
import org.opensearch.search.aggregations.bucket.filter.Filter;
import org.opensearch.transport.client.Client;

import java.util.*;

/**
 * Evidence from an OpenSearch cluster, through the engine's client: mappings ({@code _mapping}) and {@code size: 0}
 * searches with aggregations. No documents are read. An index argument may be several indices joined by commas.
 */
public class OpenSearchEvidenceSource implements EvidenceSource {
    /** cardinality counts exactly below this many values */
    private static final int PRECISION = 40000;
    private final Client client;

    public OpenSearchEvidenceSource(Client client) {
        this.client = client;
    }

    @Override
    public List<String> resolve(Collection<String> patterns) {
        Set<String> out = new TreeSet<>();
        for (String p : patterns) {
            try {
                GetMappingsResponse r = client.admin().indices().prepareGetMappings(p.split(",")).get();
                r.mappings().keySet().stream().filter(i -> !i.startsWith(".")).forEach(out::add);
            } catch (IndexNotFoundException e) {
                // a name that matches nothing: left out, the caller reports what matched
            }
        }
        return new ArrayList<>(out);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, FieldInfo> fields(String index) {
        Map<String, FieldInfo> out = new TreeMap<>();
        GetMappingsResponse r = client.admin().indices().prepareGetMappings(index.split(",")).get();
        for (MappingMetadata m : r.mappings().values()) {
            Object props = m == null ? null : m.sourceAsMap().get("properties");
            if (props instanceof Map) flatten((Map<String, Object>) props, "", null, out);
        }
        return out;
    }

    @Override
    public long count(String index) {
        SearchResponse r = search(index).setTrackTotalHits(true).get();
        return r.getHits().getTotalHits() == null ? 0 : r.getHits().getTotalHits().value();
    }

    @Override
    public Map<String, FieldStats> stats(String index, Collection<String> fields) {
        Map<String, FieldStats> out = new LinkedHashMap<>();
        List<String> list = new ArrayList<>(fields);
        if (list.isEmpty()) return out;
        SearchRequestBuilder search = search(index);
        for (int i = 0; i < list.size(); i++) {
            search.addAggregation(AggregationBuilders.cardinality("c" + i).field(list.get(i)).precisionThreshold(PRECISION));
            // documents with a value: a value_count would count an array's values, not its documents
            search.addAggregation(AggregationBuilders.filter("n" + i, QueryBuilders.existsQuery(list.get(i))));
        }
        SearchResponse r = search.get();
        for (int i = 0; i < list.size(); i++) {
            Cardinality c = r.getAggregations().get("c" + i);
            Filter n = r.getAggregations().get("n" + i);
            out.put(list.get(i), new FieldStats(c.getValue(), n.getDocCount()));
        }
        return out;
    }

    @Override
    public List<Bucket> terms(String index, String field, int size, Map<String, Object> filters) {
        SearchResponse r = search(index).setQuery(filter(filters))
                // one more than asked: an empty value ("" for a root span's parent) may be the most frequent, and is left out
                .addAggregation(AggregationBuilders.terms("v").field(field).size(size + 1)).get();
        List<Bucket> out = new ArrayList<>();
        for (Terms.Bucket b : ((Terms) r.getAggregations().get("v")).getBuckets()) {
            String key = b.getKeyAsString();
            if (key != null && !key.isEmpty() && out.size() < size) out.add(new Bucket(key, b.getDocCount()));
        }
        return out;
    }

    @Override
    public long distinctMatching(String index, String field, Collection<?> values) {
        if (values.isEmpty()) return 0;
        SearchResponse r = search(index)
                .setQuery(QueryBuilders.termsQuery(field, values))
                .addAggregation(AggregationBuilders.cardinality("m").field(field).precisionThreshold(PRECISION)).get();
        return Math.min(values.size(), ((Cardinality) r.getAggregations().get("m")).getValue());
    }

    @Override
    public Map<String, Double> determined(String index, String key, Collection<String> candidates, int buckets) {
        Map<String, Double> out = new LinkedHashMap<>();
        List<String> list = new ArrayList<>(candidates);
        if (list.isEmpty()) return out;
        TermsAggregationBuilder terms = AggregationBuilders.terms("k").field(key).size(buckets);
        for (int i = 0; i < list.size(); i++) {
            terms.subAggregation(AggregationBuilders.cardinality("d" + i).field(list.get(i)));
        }
        SearchResponse r = search(index).addAggregation(terms).get();
        List<Terms.Bucket> keys = new ArrayList<>();
        for (Terms.Bucket b : ((Terms) r.getAggregations().get("k")).getBuckets()) {
            if (b.getDocCount() >= 2) keys.add(b);   // one document determines everything trivially
        }
        if (keys.isEmpty()) {
            list.forEach(c -> out.put(c, 0.0));
            return out;
        }
        for (int i = 0; i < list.size(); i++) {
            long ok = 0;
            for (Terms.Bucket b : keys) {
                if (((Cardinality) b.getAggregations().get("d" + i)).getValue() <= 1) ok++;
            }
            out.put(list.get(i), (double) ok / keys.size());
        }
        return out;
    }

    @Override
    public List<Bucket> pairs(String index, String first, String second, int size, Map<String, Object> filters) {
        SearchResponse r = search(index).setQuery(filter(filters))
                .addAggregation(AggregationBuilders.terms("a").field(first).size(size)
                        .subAggregation(AggregationBuilders.terms("b").field(second).size(size))).get();
        List<Bucket> out = new ArrayList<>();
        for (Terms.Bucket a : ((Terms) r.getAggregations().get("a")).getBuckets()) {
            for (Terms.Bucket b : ((Terms) a.getAggregations().get("b")).getBuckets()) {
                out.add(new Bucket(a.getKeyAsString(), b.getKeyAsString(), b.getDocCount()));
            }
        }
        return out;
    }

    /** Q103: a suggestion is reviewed, not an answer: a shard that can't aggregate the field (or fails, or times out) is left out */
    private SearchRequestBuilder search(String index) {
        return client.prepareSearch(index.split(",")).setSize(0).setAllowPartialSearchResults(true);
    }

    private static BoolQueryBuilder filter(Map<String, Object> filters) {
        BoolQueryBuilder q = QueryBuilders.boolQuery();
        filters.forEach((f, v) -> q.filter(QueryBuilders.termQuery(f, v)));
        return q;
    }

    @SuppressWarnings("unchecked")
    private static void flatten(Map<String, Object> props, String prefix, String nestedIn, Map<String, FieldInfo> out) {
        for (Map.Entry<String, Object> e : props.entrySet()) {
            if (!(e.getValue() instanceof Map)) continue;
            Map<String, Object> d = (Map<String, Object>) e.getValue();
            String path = prefix + e.getKey();
            String type = d.containsKey("type") ? String.valueOf(d.get("type")) : "object";
            if (d.get("properties") instanceof Map) {
                boolean nested = "nested".equals(type);
                out.putIfAbsent(path, new FieldInfo(path, nested ? "nested" : "object", nestedIn));
                flatten((Map<String, Object>) d.get("properties"), path + ".", nested ? path : nestedIn, out);
            } else {
                FieldInfo info = new FieldInfo(path, type, nestedIn);
                if (Boolean.FALSE.equals(d.get("doc_values")) || "false".equals(String.valueOf(d.get("doc_values")))) info.withoutDocValues();
                out.putIfAbsent(path, info);
                // multi-fields: a text field's keyword sub-field is the one aggregations and term queries use
                if (d.get("fields") instanceof Map) {
                    ((Map<String, Object>) d.get("fields")).forEach((sub, def) -> {
                        if (def instanceof Map && ((Map<String, Object>) def).get("type") != null) {
                            out.putIfAbsent(path + "." + sub, new FieldInfo(path + "." + sub, String.valueOf(((Map<String, Object>) def).get("type")), nestedIn));
                        }
                    });
                }
            }
        }
    }
}
