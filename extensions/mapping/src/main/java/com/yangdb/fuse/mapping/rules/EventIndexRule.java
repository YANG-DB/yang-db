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
import com.yangdb.fuse.mapping.draft.KeyCandidate;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Any index not claimed by an earlier rule: one entity per document ({@code mapping: Event}). Indices that name the
 * same entity and have the same fields (rolling indices, {@code logs-2026.11.29}, {@code logs-2026.11.30}) are one
 * entity. The id field is a keyword field every document has, with as many values as documents; names like an id are
 * preferred; without one, the document {@code _id}. The other keyword fields with repeating values become key
 * candidates for LINK and DERIVE (a field named like an id is one even with unique values: it may link).
 */
public class EventIndexRule implements SuggestionRule {
    @Override
    public String name() {
        return "event-index";
    }

    @Override
    public Phase phase() {
        return Phase.DETECT;
    }

    @Override
    public int order() {
        return 900;
    }

    @Override
    public String description() {
        return "one entity per document of an existing index, keyed by its unique field; key candidates for the next phases";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (String index : ctx.draft().indices) {
            if (ctx.draft().claimed.contains(index)) continue;
            if (ctx.count(index) == 0) {
                ctx.note(index + ": empty, not mapped");
                ctx.draft().claimed.add(index);
                continue;
            }
            String key = ctx.namer().entityOfIndex(index) + "#" + new TreeSet<>(ctx.fields(index).keySet());
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(index);
        }
        for (List<String> members : groups.values()) {
            ctx.draft().claimed.addAll(members);
            String joined = String.join(",", members);
            Map<String, FieldInfo> fields = ctx.fields(members.get(0));
            long docs = ctx.count(joined);
            Map<String, FieldStats> stats = ctx.stats(joined);
            SuggestSettingsView s = new SuggestSettingsView(ctx);

            List<String> unique = fields.values().stream()
                    .filter(f -> f.isKeyword() && f.nestedIn == null && stats.containsKey(f.path))
                    .filter(f -> stats.get(f.path).present == docs && stats.get(f.path).distinct >= s.uniqueShare * docs)
                    .map(f -> f.path)
                    .sorted(Comparator.comparing((String p) -> !Names.idLike(p)).thenComparing(String::length).thenComparing(p -> p))
                    .collect(Collectors.toList());
            String idField = unique.isEmpty() ? "_id" : unique.get(0);

            String type = uniqueName(ctx, ctx.namer().entityOfIndex(members.get(0)));
            DraftEntity e = new DraftEntity(type, DraftEntity.Kind.EVENT);
            e.indices.addAll(members);
            e.idField = idField;
            for (FieldInfo f : fields.values()) {
                if (f.nestedIn != null || f.isNested() || "object".equals(f.type)) continue;
                if (isSubField(f, fields)) continue;   // name.keyword: the same value as name
                e.property(Names.propertyName(f.path), f.path, f.ontologyType());
            }
            if (fields.values().stream().anyMatch(FieldInfo::isNested)) {
                ctx.note(type + ": nested objects (" + fields.values().stream().filter(FieldInfo::isNested).map(f -> f.path)
                        .collect(Collectors.joining(", ")) + ") are not mapped yet");
            }
            e.confidence = unique.isEmpty() ? Confidence.MEDIUM : Confidence.HIGH;
            e.reason = unique.isEmpty() ? "no keyword field is unique in every document: the document _id is the id"
                    : idField + " is unique in every document";
            ctx.draft().entities.add(e);
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("documents", docs);
            facts.put("idField", idField);
            facts.put("uniqueFields", unique);
            ctx.evidence("entity:" + type, e.confidence, e.reason, facts);

            // key candidates: keyword fields with repeating values, or named like an id
            for (FieldInfo f : fields.values()) {
                FieldStats st = stats.get(f.path);
                if (!f.isKeyword() || f.nestedIn != null || st == null || f.path.equals(idField) || st.distinct <= 1) continue;
                // values repeat among the documents that have the field (a sparse field counts its own documents);
                // one whose values hardly repeat is set aside, but sampled: it may still hold another entity's ids
                boolean asideField = st.distinct > s.keyShare * st.present && !Names.idLike(f.path);
                KeyCandidate k = new KeyCandidate(joined, type, f.path);
                k.consumed = asideField;
                k.setAside = asideField;
                k.distinct = st.distinct;
                k.present = st.present;
                ctx.evidence().terms(joined, f.path, ctx.settings().sampleValues, Collections.emptyMap())
                        .forEach(b -> k.sample.add(b.keyAsString()));
                ctx.draft().candidates.add(k);
            }
        }
    }

    /** a multi-field's sub-field (name.keyword under the text field name) */
    static boolean isSubField(FieldInfo f, Map<String, FieldInfo> fields) {
        int dot = f.path.lastIndexOf('.');
        if (dot < 0) return false;
        FieldInfo parent = fields.get(f.path.substring(0, dot));
        return parent != null && !"object".equals(parent.type) && !parent.isNested();
    }

    static String uniqueName(SuggestionContext ctx, String name) {
        String n = name;
        for (int i = 2; ctx.draft().entity(n).isPresent(); i++) n = name + i;
        return n;
    }

    /** the settings, read once */
    private static final class SuggestSettingsView {
        final double uniqueShare;
        final double keyShare;

        SuggestSettingsView(SuggestionContext ctx) {
            this.uniqueShare = ctx.settings().uniqueShare;
            this.keyShare = ctx.settings().keyShare;
        }
    }
}
