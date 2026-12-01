package com.yangdb.fuse.mapping.rules;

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

import com.yangdb.fuse.mapping.api.Confidence;
import com.yangdb.fuse.mapping.draft.DraftEntity;
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.draft.KeyCandidate;
import com.yangdb.fuse.mapping.spi.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A key field whose sampled values are another Event entity's ids is a {@code Field} relationship to it, within an
 * index ({@code parentSpanId} -> Span) or across indices ({@code logs.spanId} -> Span).
 */
public class LinkRule implements SuggestionRule {
    @Override
    public String name() {
        return "link";
    }

    @Override
    public Phase phase() {
        return Phase.LINK;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String description() {
        return "a field whose values are another entity's ids becomes a relationship to it";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        for (KeyCandidate k : ctx.draft().candidates) {
            if ((k.consumed && !k.setAside) || k.sample.isEmpty() || Names.label(k.field)) continue;
            DraftEntity best = null;
            double bestCoverage = 0;
            for (DraftEntity target : ctx.draft().entities) {
                if (target.kind != DraftEntity.Kind.EVENT || "_id".equals(target.idField)) continue;
                double coverage = (double) ctx.evidence().distinctMatching(String.join(",", target.indices), target.idField, k.sample)
                        / k.sample.size();
                if (coverage > bestCoverage) {
                    best = target;
                    bestCoverage = coverage;
                }
            }
            if (best == null || bestCoverage < ctx.settings().linkCoverage) continue;
            k.consumed = true;
            k.setAside = false;
            DraftRelation r = new DraftRelation(ctx.namer().relationOfField(k.ownerType, k.field, best.type), DraftRelation.Kind.FIELD);
            r.pairs.add(new DraftRelation.Pair(k.ownerType, best.type));
            r.indices.addAll(java.util.Arrays.asList(k.index.split(",")));
            r.targetIdField = k.field;
            r.confidence = bestCoverage >= ctx.settings().strongLinkCoverage ? Confidence.HIGH : Confidence.MEDIUM;
            r.reason = String.format("%.0f%% of the sampled values of %s are %s ids (%s)", 100 * bestCoverage, k.field, best.type, best.idField);
            ctx.draft().relations.add(r);
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("field", k.field);
            facts.put("target", best.type);
            facts.put("coverage", Math.round(bestCoverage * 1000) / 1000.0);
            facts.put("sampled", k.sample.size());
            ctx.evidence("relation:" + r.type, r.confidence, r.reason, facts);
        }
    }
}
