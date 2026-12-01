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

import com.yangdb.fuse.mapping.draft.DraftEntity;
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.draft.PropertyRef;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;

/**
 * The request's renames, last of the names: a type ({@code "Span": "Operation"}, entity or relationship) or a
 * property of an entity type ({@code "Span.serviceName": "service"}). The fields keep their names: an Event's
 * {@code fields} and a Derived entity's redundant fields map the new names onto them. YANG-DB's own layout stores
 * properties under their names, so its properties can't be renamed (noted); its types can.
 */
public class RenamesRule implements SuggestionRule {
    @Override
    public String name() {
        return "renames";
    }

    @Override
    public Phase phase() {
        return Phase.NAME;
    }

    @Override
    public int order() {
        return 900;
    }

    @Override
    public String description() {
        return "the request's renames of types and properties";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        Map<String, String> renames = ctx.renames();
        if (renames.isEmpty()) return;
        // properties first, under the old type names
        renames.forEach((from, to) -> {
            int dot = from.indexOf('.');
            if (dot > 0) property(ctx, from.substring(0, dot), from.substring(dot + 1), to);
        });
        renames.forEach((from, to) -> {
            if (from.indexOf('.') < 0) type(ctx, from, to);
        });
    }

    private void type(SuggestionContext ctx, String from, String to) {
        if (from.equals(to)) return;
        boolean taken = ctx.draft().entity(to).isPresent() || ctx.draft().relations.stream().anyMatch(r -> r.type.equals(to));
        Optional<DraftEntity> entity = ctx.draft().entity(from);
        Optional<DraftRelation> relation = ctx.draft().relations.stream().filter(r -> r.type.equals(from)).findFirst();
        if (!entity.isPresent() && !relation.isPresent()) {
            ctx.note("rename " + from + ": there is no such type");
            return;
        }
        if (taken || to.isEmpty()) {
            ctx.note("rename " + from + " to " + to + ": the name is " + (to.isEmpty() ? "empty" : "taken"));
            return;
        }
        if (entity.isPresent()) {
            entity.get().type = to;
            for (DraftRelation r : ctx.draft().relations) {
                List<DraftRelation.Pair> pairs = new ArrayList<>();
                for (DraftRelation.Pair p : r.pairs) pairs.add(new DraftRelation.Pair(p.a.equals(from) ? to : p.a, p.b.equals(from) ? to : p.b));
                r.pairs.clear();
                r.pairs.addAll(pairs);
            }
            for (DraftEntity e : ctx.draft().entities) if (from.equals(e.nestedIn)) e.nestedIn = to;
            ctx.renameEvidence("entity:" + from, "entity:" + to);
        } else {
            relation.get().type = to;
            ctx.renameEvidence("relation:" + from, "relation:" + to);
        }
        ctx.renameEvidencePrefix("property:" + from + ".", "property:" + to + ".");
    }

    private void property(SuggestionContext ctx, String type, String from, String to) {
        Optional<DraftEntity> entity = ctx.draft().entity(type);
        if (!entity.isPresent() || !entity.get().properties.containsKey(from)) {
            ctx.note("rename " + type + "." + from + ": there is no such property");
            return;
        }
        DraftEntity e = entity.get();
        if (e.kind != DraftEntity.Kind.EVENT && e.kind != DraftEntity.Kind.DERIVED) {
            ctx.note("rename " + type + "." + from + ": properties of YANG-DB's own layout are stored under their names");
            return;
        }
        if (e.properties.containsKey(to) || to.isEmpty() || "id".equals(to) || "type".equals(to)) {
            ctx.note("rename " + type + "." + from + " to " + to + ": the name is taken");
            return;
        }
        Map<String, PropertyRef> props = new LinkedHashMap<>();
        e.properties.forEach((p, ref) -> props.put(p.equals(from) ? to : p, ref));
        e.properties.clear();
        e.properties.putAll(props);
        if (e.kind == DraftEntity.Kind.DERIVED) {
            // a Derived entity's properties are redundant fields of the relationships to it
            for (DraftRelation r : ctx.draft().relations) {
                if (r.pairs.stream().noneMatch(p -> p.b.equals(type)) || !r.redundant.containsKey(from)) continue;
                Map<String, DraftRelation.RedundantRef> red = new LinkedHashMap<>();
                r.redundant.forEach((p, ref) -> red.put(p.equals(from) ? to : p, ref));
                r.redundant.clear();
                r.redundant.putAll(red);
            }
        }
        ctx.renameEvidence("property:" + type + "." + from, "property:" + type + "." + to);
    }
}
