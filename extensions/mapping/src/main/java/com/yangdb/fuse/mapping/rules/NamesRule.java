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
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;

/**
 * Relationship names that work in one ontology:
 * <ul>
 *   <li>Field relationships of one name reading the same field from different entities are one type with several
 *   pairs ({@code Trace} from Span and from Log, both by {@code traceId});</li>
 *   <li>a relationship named like an entity gets a {@code Has} prefix ({@code Service} -> {@code HasService});</li>
 *   <li>any other clash gets a number.</li>
 * </ul>
 */
public class NamesRule implements SuggestionRule {
    @Override
    public String name() {
        return "names";
    }

    @Override
    public Phase phase() {
        return Phase.NAME;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String description() {
        return "one relationship type per name, and no relationship named like an entity";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        List<DraftRelation> merged = new ArrayList<>();
        for (DraftRelation r : ctx.draft().relations) {
            // one relationship per source type: the engine follows a Field relationship from its target end through its
            // first pair only (KNOWN_ISSUES Q25), so Log -> Service and Span -> Service stay two types
            Optional<DraftRelation> same = merged.stream().filter(m -> m.type.equals(r.type) && m.kind == DraftRelation.Kind.FIELD
                    && r.kind == DraftRelation.Kind.FIELD && Objects.equals(m.targetIdField, r.targetIdField)
                    && m.pairs.stream().anyMatch(p -> r.pairs.stream().anyMatch(q -> q.a.equals(p.a) && q.b.equals(p.b)))).findFirst();
            if (same.isPresent()) {
                DraftRelation m = same.get();
                r.pairs.forEach(p -> { if (!m.pairs.contains(p)) m.pairs.add(p); });
                r.indices.forEach(i -> { if (!m.indices.contains(i)) m.indices.add(i); });
                r.redundant.forEach(m.redundant::putIfAbsent);
                m.confidence = m.confidence.min(r.confidence);
            } else {
                merged.add(r);
            }
        }
        ctx.draft().relations.clear();
        ctx.draft().relations.addAll(merged);

        // a name several source types share: each gets its source's name (SpanHasService, LogHasService)
        Map<String, Long> sharing = new HashMap<>();
        ctx.draft().relations.forEach(r -> sharing.merge(r.type, 1L, Long::sum));
        for (DraftRelation r : ctx.draft().relations) {
            if (sharing.get(r.type) < 2 || r.pairs.isEmpty()) continue;
            String base = ctx.draft().entity(r.type).isPresent() ? "Has" + r.type : r.type;
            String name = r.pairs.get(0).a + base;
            ctx.renameOneEvidence("relation:" + r.type, "relation:" + name);
            r.type = name;
        }
        Set<String> used = new HashSet<>();
        ctx.draft().entities.forEach(e -> used.add(e.type));
        for (DraftRelation r : ctx.draft().relations) {
            String name = r.type;
            if (ctx.draft().entity(name).isPresent()) name = "Has" + name;
            String base = name;
            for (int i = 2; used.contains(name); i++) name = base + i;
            used.add(name);
            if (!name.equals(r.type)) {
                ctx.renameEvidence("relation:" + r.type, "relation:" + name);
                r.type = name;
            }
        }
        if (ctx.draft().relations.stream().anyMatch(r -> r.confidence == Confidence.LOW)) {
            ctx.note("low-confidence relationships are in the draft; check them before registering");
        }
    }
}
