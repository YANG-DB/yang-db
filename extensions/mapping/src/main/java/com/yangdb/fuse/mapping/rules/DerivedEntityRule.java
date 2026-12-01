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
 * Which key candidates are entities of their own, and which fields belong to them. A key's properties are the fields
 * with one value per key value; they stop being candidates themselves ({@code OriginCityName} is the airport's).
 * Keys are taken in this order: named like an id, named like a name, determining more fields. Confidence: high when
 * named like a reference, medium when the key determines other fields, low otherwise (MERGE keeps a low one a
 * property and offers it as an alternative). Fields named like a label ({@code name}, {@code title}) stay properties.
 */
public class DerivedEntityRule implements SuggestionRule {
    @Override
    public String name() {
        return "derived-entity";
    }

    @Override
    public Phase phase() {
        return Phase.DERIVE;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String description() {
        return "key fields that are entities of their own (Derived), with the fields they determine as properties";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        Map<String, List<KeyCandidate>> byIndex = new LinkedHashMap<>();
        ctx.draft().candidates.stream().filter(k -> !k.consumed).forEach(k -> byIndex.computeIfAbsent(k.index, i -> new ArrayList<>()).add(k));
        for (Map.Entry<String, List<KeyCandidate>> e : byIndex.entrySet()) {
            String index = e.getKey();
            List<KeyCandidate> keys = e.getValue();
            DraftEntity owner = ctx.draft().entity(keys.get(0).ownerType).orElse(null);
            // the fields a key could determine: the index's aggregatable keyword, number and date fields, except the id
            List<String> others = ctx.fields(index.split(",")[0]).values().stream()
                    .filter(f -> f.isAggregatable() && (owner == null || !f.path.equals(owner.idField)))
                    .map(f -> f.path).collect(Collectors.toList());
            Map<KeyCandidate, Map<String, Double>> determined = new LinkedHashMap<>();
            for (KeyCandidate k : keys) {
                List<String> candidates = others.stream().filter(o -> !o.equals(k.field)).collect(Collectors.toList());
                Map<String, Double> shares = ctx.evidence().determined(index, k.field, candidates, ctx.settings().dependencyBuckets);
                Map<String, Double> deps = new LinkedHashMap<>();
                Map<String, FieldStats> st = ctx.stats(index);
                // a field with one value, or none, in the whole index is "determined" by anything: no evidence
                shares.forEach((f, share) -> { if (share >= ctx.settings().nearDependencyShare && (st.get(f) == null || st.get(f).distinct > 1)) deps.put(f, share); });
                determined.put(k, deps);
            }
            List<KeyCandidate> ranked = new ArrayList<>(keys);
            ranked.sort(Comparator.comparing((KeyCandidate k) -> !Names.idLike(k.field))
                    .thenComparing(k -> !Names.nameLike(k.field))
                    .thenComparing(k -> -strict(determined.get(k), ctx, index).size())
                    .thenComparing(k -> k.field));
            Set<String> taken = new HashSet<>();
            for (KeyCandidate k : ranked) {
                if (taken.contains(k.field)) {
                    k.consumed = true;   // a property of a key taken before it
                    continue;
                }
                taken.add(k.field);
                // unique where present and not a link: nothing repeats, so nothing to be an entity of
                if (Names.label(k.field) || k.distinct > ctx.settings().keyShare * Math.max(1, k.present)) {
                    k.consumed = true;
                    continue;
                }
                Map<String, Double> deps = new LinkedHashMap<>();
                determined.get(k).forEach((f, share) -> { if (!taken.contains(f)) deps.put(f, share); });
                // a field the key determines that also identifies something else is left to its own rule
                deps.keySet().removeIf(f -> Names.idLike(f) && !mutual(determined, keys, k, f));
                k.dependents = deps;
                taken.addAll(deps.keySet());
                boolean named = Names.idLike(k.field) || Names.nameLike(k.field);
                k.confidence = named ? Confidence.HIGH : strict(deps, ctx, index).isEmpty() ? Confidence.LOW : Confidence.MEDIUM;
                k.reason = named ? k.field + " is named like a reference to something else"
                        : k.confidence == Confidence.MEDIUM ? k.field + " determines " + String.join(", ", strict(deps, ctx, index).keySet())
                        : k.field + " has repeating values (" + k.distinct + "), but nothing says it is a thing of its own";
            }
        }
    }

    /**
     * The dependents that are evidence of an entity: fully determined, and with more than two values. A yes/no field
     * determined by a key (FlightDelayType -> FlightDelay) says little; it stays a property all the same.
     */
    private static Map<String, Double> strict(Map<String, Double> deps, SuggestionContext ctx, String index) {
        Map<String, Double> out = new LinkedHashMap<>();
        Map<String, FieldStats> stats = ctx.stats(index);
        Map<String, FieldInfo> fields = ctx.fields(index.split(",")[0]);
        deps.forEach((f, s) -> {
            boolean informative = !"boolean".equals(fields.get(f) == null ? null : fields.get(f).type)
                    && (stats.get(f) == null || stats.get(f).distinct > 2);
            if (s >= ctx.settings().dependencyShare && informative) out.put(f, s);
        });
        return out;
    }

    /** the key and the field determine each other: two names of one thing (OriginAirportID and Origin) */
    private static boolean mutual(Map<KeyCandidate, Map<String, Double>> determined, List<KeyCandidate> keys, KeyCandidate k, String f) {
        return keys.stream().filter(o -> o.field.equals(f)).anyMatch(o -> determined.get(o).containsKey(k.field));
    }
}
