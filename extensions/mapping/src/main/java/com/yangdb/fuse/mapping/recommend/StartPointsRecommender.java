package com.yangdb.fuse.mapping.recommend;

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
import com.yangdb.fuse.mapping.spi.Recommender.Recommendation;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;

/**
 * Where queries should start. A query reads every vertex of the type it starts at that its conditions don't rule
 * out: small types (a few services, a few hundred airports) are cheap places to start, and a large type should be
 * filtered by a selective property or a time range. Gives the size of each type, and for each large one (more than
 * {@code largeType} vertices) the properties that narrow it most.
 */
public class StartPointsRecommender implements Recommender {
    @Override
    public String name() {
        return "start-points";
    }

    @Override
    public String description() {
        return "the size of each entity type, small types to start queries at, and filters for large ones";
    }

    @Override
    public List<Recommendation> recommend(CheckContext ctx) {
        List<Recommendation> out = new ArrayList<>();
        Map<String, Long> sizes = new LinkedHashMap<>();
        Map<String, Entity> byType = new HashMap<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            long size = ctx.size(e);
            if (size >= 0) {
                sizes.put(e.getType(), size);
                byType.put(e.getType(), e);
            }
        }
        if (sizes.isEmpty()) return out;
        List<Map.Entry<String, Long>> sorted = sizes.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey())).collect(Collectors.toList());
        long large = ctx.settings().largeType;
        List<String> small = sorted.stream().filter(s -> s.getValue() > 0 && s.getValue() <= large).map(s -> s.getKey() + " (" + s.getValue() + ")")
                .collect(Collectors.toList());
        Map<String, Object> ordered = new LinkedHashMap<>();
        sorted.forEach(s -> ordered.put(s.getKey(), s.getValue()));
        if (sizes.size() > 1) {
            out.add(new Recommendation(name(), "start", "ontology",
                    (small.isEmpty() ? "Every type has more than " + large + " vertices: filter where a query starts"
                            : "Start queries at the smaller types: " + String.join(", ", small.subList(0, Math.min(4, small.size()))))
                            + ". Vertices per type: " + sorted.stream().map(s -> s.getKey() + " " + s.getValue()).collect(Collectors.joining(", ")))
                    .fact("sizes", ordered).fact("largeType", large));
        }
        for (Map.Entry<String, Long> s : sorted) {
            if (s.getValue() <= large) continue;
            Entity e = byType.get(s.getKey());
            if (DERIVED.equals(mapping(e))) {
                out.add(new Recommendation(name(), "start", "entity:" + e.getType(),
                        e.getType() + " has " + s.getValue() + " distinct values; a query starting at all of them aggregates them all. "
                                + "Filter it by its id, or start at the documents that point at it").fact("vertices", s.getValue()));
                continue;
            }
            List<String> indices = ctx.indicesOf(e);
            String joined = String.join(",", indices);
            List<Map<String, Object>> filters = new ArrayList<>();
            List<String> dates = new ArrayList<>(), numbers = new ArrayList<>();
            for (String property : ctx.ontologyProperties(e.getType())) {
                String field = fieldOf(e, property);
                if (field.equals(idField(e)) || !ctx.aggregatableEverywhere(indices, field)) continue;
                FieldInfo info = ctx.fields(indices.get(0)).get(field);
                if ("date".equals(info.type) || "date_nanos".equals(info.type)) {
                    dates.add(property);
                    continue;
                }
                if (!info.isKeyword() && !"ip".equals(info.type)) {
                    // a measurement (a price, a duration) narrows by range, not by value
                    if (!"boolean".equals(info.type)) numbers.add(property);
                    continue;
                }
                FieldStats st = ctx.stats(joined, field);
                if (st == null || st.distinct < 2) continue;
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("property", property);
                f.put("field", field);
                f.put("distinct", st.distinct);
                f.put("perValue", Math.round((double) st.present / st.distinct));
                filters.add(f);
            }
            filters.sort(Comparator.comparingLong((Map<String, Object> f) -> (Long) f.get("distinct")).reversed());
            List<Map<String, Object>> best = filters.subList(0, Math.min(3, filters.size()));
            StringBuilder advice = new StringBuilder(e.getType() + " has " + s.getValue() + " vertices; a query starting at "
                    + e.getType() + " without conditions reads them all.");
            if (!best.isEmpty()) {
                advice.append(" Filter it by ").append(best.stream().map(f -> f.get("property") + " (" + f.get("distinct")
                        + " values, about " + f.get("perValue") + " each)").collect(Collectors.joining(", ")));
            }
            List<String> ranges = new ArrayList<>(dates);
            ranges.addAll(numbers);
            ranges = ranges.subList(0, Math.min(3, ranges.size()));
            if (!ranges.isEmpty()) advice.append(best.isEmpty() ? " Filter it by a range of " : "; or a range of ").append(String.join(", ", ranges));
            if (!small.isEmpty()) advice.append(best.isEmpty() && ranges.isEmpty() ? " Start" : ", or start").append(" at ").append(small.get(0));
            out.add(new Recommendation(name(), "start", "entity:" + e.getType(), advice.append('.').toString())
                    .fact("vertices", s.getValue()).fact("filters", best).fact("ranges", ranges));
        }
        return out;
    }
}
