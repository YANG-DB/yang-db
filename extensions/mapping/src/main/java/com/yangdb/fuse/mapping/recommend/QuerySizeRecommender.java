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
 * What one hop reads, per Field relationship: from the document it is a lookup of the ids it holds; back from a
 * target vertex it is every document holding that id. Gives the average and the largest number of documents per
 * target (the most frequent value), so a query that starts at a busy service or airport is no surprise.
 */
public class QuerySizeRecommender implements Recommender {
    @Override
    public String name() {
        return "query-size";
    }

    @Override
    public String description() {
        return "documents read per hop of each Field relationship: the average and the largest";
    }

    @Override
    public List<Recommendation> recommend(CheckContext ctx) {
        List<Recommendation> out = new ArrayList<>();
        for (Relation r : ctx.indexProvider().getRelations()) {
            String field = targetIdField(r);
            List<String> indices = ctx.indicesOf(r);
            String[] ends = ctx.ends(r.getType());
            if (!FIELD.equals(mapping(r)) || field == null || ends == null || indices.isEmpty() || !ctx.aggregatableEverywhere(indices, field)) continue;
            String joined = String.join(",", indices);
            FieldStats st = ctx.stats(joined, field);
            if (st == null || st.distinct == 0) continue;
            List<Bucket> top = ctx.evidence().terms(joined, field, 1, Collections.emptyMap());
            long max = top.isEmpty() ? 0 : top.get(0).count;
            String maxValue = top.isEmpty() ? null : top.get(0).keyAsString();
            double avg = (double) st.present / st.distinct;
            String a = String.join(" or ", ctx.sources(r.getType())), b = ends[1];
            String advice = String.format("Back from one %s over %s, a query reads %s %s documents on average%s; "
                            + "from %s %s it is a lookup of the ids it holds. %d %s documents have a %s.",
                    b, r.getType(), avg < 10 ? String.format("%.1f", avg) : String.valueOf(Math.round(avg)), a,
                    max > 0 ? String.format(", at most %d (%s)", max, maxValue) : "",
                    article(a), a, st.present, a, field);
            Recommendation rec = new Recommendation(name(), "size", "relation:" + r.getType(), advice)
                    .fact("withValue", st.present).fact("targets", st.distinct).fact("average", Math.round(avg * 10) / 10.0)
                    .fact("max", max).fact("maxValue", maxValue);
            if (max == 0) rec.facts.remove("maxValue");
            if (max > ctx.settings().largeType) {
                rec.advice += " One " + b + " (" + maxValue + ") leads to more than " + ctx.settings().largeType + " documents: filter the "
                        + a + " side too when a query goes through it.";
            }
            out.add(rec);
        }
        return out;
    }

    static String article(String word) {
        return !word.isEmpty() && "AEIOUaeiou".indexOf(word.charAt(0)) >= 0 ? "an" : "a";
    }
}
