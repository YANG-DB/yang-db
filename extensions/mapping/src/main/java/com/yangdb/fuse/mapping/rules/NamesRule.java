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
 *   <li>Field relationships of one name reading the same field from different entities into the same target are one
 *   type with several pairs ({@code HasTrace} from Span and from Log, both by {@code traceId});</li>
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
            // one type for every source: Log -> Service and Span -> Service are one HasService, each pair reading its
            // source's index (the engine follows every pair since 0.13.0, KNOWN_ISSUES Q25)
            Optional<DraftRelation> same = merged.stream().filter(m -> sameFieldRelation(m, r)).findFirst();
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

        // a name several relations still share (another link field, a different target): each gets its source's name
        Map<String, Long> sharing = new HashMap<>();
        ctx.draft().relations.forEach(r -> sharing.merge(r.type, 1L, Long::sum));
        // a type with several sources keeps the plain name: it has no one source to be named after
        Set<DraftRelation> keep = new HashSet<>();
        Map<String, List<DraftRelation>> byName = new HashMap<>();
        ctx.draft().relations.forEach(r -> byName.computeIfAbsent(r.type, k -> new ArrayList<>()).add(r));
        byName.values().forEach(rs -> rs.stream().filter(r -> r.pairs.stream().map(p -> p.a).distinct().count() > 1)
                .limit(1).forEach(keep::add));
        for (DraftRelation r : ctx.draft().relations) {
            if (sharing.get(r.type) < 2 || r.pairs.isEmpty() || keep.contains(r)) continue;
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

    /**
     * Two Field relationships that can be one type: the same name, the same link field, the same target type, the
     * same partitioning, and the same far-end properties read from the same fields. The engine keeps one link field and
     * one set of redundant fields per relationship type; each pair reads its own source's indices.
     */
    static boolean sameFieldRelation(DraftRelation m, DraftRelation r) {
        if (!m.type.equals(r.type) || m.kind != DraftRelation.Kind.FIELD || r.kind != DraftRelation.Kind.FIELD
                || !Objects.equals(m.targetIdField, r.targetIdField) || !Objects.equals(m.partition.kind, r.partition.kind)
                || m.pairs.isEmpty() || r.pairs.isEmpty()) {
            return false;
        }
        Set<String> targets = new HashSet<>();
        m.pairs.forEach(p -> targets.add(p.b));
        r.pairs.forEach(p -> targets.add(p.b));
        if (targets.size() != 1) return false;
        // one set of redundant fields for every source: a source without one of them would leave it empty
        // (spans carry traceGroup, logs don't: Span -> Trace and Log -> Trace stay two types)
        return m.redundant.keySet().equals(r.redundant.keySet()) && r.redundant.entrySet().stream()
                .allMatch(e -> Objects.equals(m.redundant.get(e.getKey()).field, e.getValue().field));
    }
}
