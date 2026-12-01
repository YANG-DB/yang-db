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
 * Rolling indices (a date or a counter at the end of the name: {@code logs-2026.11.30}, {@code
 * otel-v1-apm-span-000001}) listed by name: a pattern includes the ones that come next. Types partitioned by time
 * (YANG-DB's own layout) are left alone; their index names are the partitions.
 */
public class IndexPatternsRecommender implements Recommender {
    /** a name that ends in a date (2026.11.30, 2026-11, 20261130) or a counter of four digits or more */
    static final java.util.regex.Pattern ROLLING =
            java.util.regex.Pattern.compile("^(.*?[-_.])(\\d{4}[-_.]\\d{2}([-_.]\\d{2})?|\\d{4,})$");

    @Override
    public String name() {
        return "index-patterns";
    }

    @Override
    public String description() {
        return "patterns for indices that roll over, so the new ones are read too";
    }

    @Override
    public List<Recommendation> recommend(CheckContext ctx) {
        List<Recommendation> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            if (!"time".equals(e.getPartition()) && e.getProps() != null) advise(ctx, "entity:" + e.getType(), e.getProps().getValues(), out);
        }
        for (Relation r : ctx.indexProvider().getRelations()) {
            if (!"time".equals(r.getPartition()) && r.getProps() != null) advise(ctx, "relation:" + r.getType(), r.getProps().getValues(), out);
        }
        return out;
    }

    private void advise(CheckContext ctx, String element, List<String> values, List<Recommendation> out) {
        if (values == null || values.isEmpty()) return;
        Map<String, List<String>> byStem = new LinkedHashMap<>();
        List<String> kept = new ArrayList<>();
        for (String v : values) {
            java.util.regex.Matcher m = ROLLING.matcher(v);
            if (!v.contains("*") && m.matches()) byStem.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(v);
            else kept.add(v);
        }
        if (byStem.isEmpty()) return;
        List<String> patterns = new ArrayList<>();
        for (Map.Entry<String, List<String>> stem : byStem.entrySet()) {
            String pattern = stem.getKey() + "*";
            patterns.add(pattern);
            List<String> matched = ctx.resolve(Collections.singletonList(pattern));
            List<String> more = matched.stream().filter(i -> !values.contains(i)).collect(Collectors.toList());
            String advice = (stem.getValue().size() == 1 ? stem.getValue().get(0) + " looks like one of a series of indices"
                    : stem.getValue().size() + " indices of one series are listed by name (" + String.join(", ", stem.getValue()) + ")")
                    + ": read them as " + pattern + ", so the indices that come next are included"
                    + (more.isEmpty() ? "" : ". It matches " + more.size() + " more now: " + String.join(", ", more.subList(0, Math.min(5, more.size())))
                    + (more.size() > 5 ? ", …" : ""));
            Recommendation r = new Recommendation(name(), "pattern", element, advice)
                    .fact("listed", stem.getValue()).fact("pattern", pattern).fact("matches", matched.size());
            if (!more.isEmpty()) r.fact("more", more);
            out.add(r);
        }
        List<String> values2 = new ArrayList<>(kept);
        values2.addAll(patterns);
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("values", values2);
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("props", props);
        out.get(out.size() - 1).change(change);
    }
}
