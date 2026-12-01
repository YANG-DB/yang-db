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

import com.yangdb.fuse.mapping.api.Alternative;
import com.yangdb.fuse.mapping.api.Confidence;
import com.yangdb.fuse.mapping.draft.DraftEntity;
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.draft.KeyCandidate;
import com.yangdb.fuse.mapping.draft.PropertyRef;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * One {@code Derived} entity for key fields with the same values ({@code OriginAirportID} and {@code DestAirportID}:
 * Airport; {@code serviceName} in spans and in logs: Service), with the properties the keys determine, and a
 * {@code Field} relationship from each key's entity to it. A low-confidence key stays a property of its document's
 * entity, and the choice is offered as an {@link Alternative}.
 */
public class MergeRule implements SuggestionRule {
    @Override
    public String name() {
        return "merge";
    }

    @Override
    public Phase phase() {
        return Phase.MERGE;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String description() {
        return "one Derived entity per set of key fields with the same values, and a Field relationship from each";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        List<KeyCandidate> keys = ctx.draft().candidates.stream()
                .filter(k -> !k.consumed && k.confidence != null).collect(Collectors.toList());
        List<List<KeyCandidate>> groups = new ArrayList<>();
        for (KeyCandidate k : keys) {
            String choice = ctx.choice(element(k));
            boolean entity = choice != null ? "entity".equals(choice) : k.confidence != Confidence.LOW;
            if (!entity) {
                offer(ctx, k, choice != null);
                continue;
            }
            Optional<List<KeyCandidate>> group = groups.stream().filter(g -> g.stream().anyMatch(o -> overlaps(ctx, o, k))).findFirst();
            if (group.isPresent()) group.get().add(k);
            else groups.add(new ArrayList<>(Collections.singletonList(k)));
        }
        Map<DraftEntity, List<KeyCandidate>> derived = new LinkedHashMap<>();
        for (List<KeyCandidate> g : groups) {
            String name = EventIndexRule.uniqueName(ctx, ctx.namer().entityOfFields(g.stream().map(k -> k.field).collect(Collectors.toList())));
            DraftEntity e = new DraftEntity(name, DraftEntity.Kind.DERIVED);
            e.confidence = g.stream().map(k -> k.confidence).reduce(Confidence.HIGH, Confidence::min);
            e.reason = g.get(0).reason + (g.size() > 1 ? "; " + g.size() + " fields with the same values" : "");
            if (g.stream().anyMatch(k -> "entity".equals(ctx.choice(element(k))))) {
                e.confidence = Confidence.HIGH;
                e.reason = "an entity, as chosen; " + e.reason;
            }
            g.forEach(k -> e.sources.add(k.source()));
            // properties: each key's dependents, named relative to the key (OriginCityName for OriginAirportID: cityName)
            Map<KeyCandidate, Map<String, String>> propOfField = new LinkedHashMap<>();
            for (KeyCandidate k : g) {
                Map<String, String> m = new LinkedHashMap<>();
                k.dependents.forEach((field, share) -> {
                    String prop = ctx.namer().propertyOfField(k.field, field);
                    m.put(field, prop);
                    PropertyRef ref = e.properties.computeIfAbsent(prop, p ->
                            new PropertyRef(field, ctx.fields(k.index.split(",")[0]).get(field).ontologyType()));
                    ref.consistency = ref.consistency == null ? share : Math.min(ref.consistency, share);
                });
                propOfField.put(k, m);
            }
            ctx.draft().entities.add(e);
            derived.put(e, g);
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("sources", e.sources);
            facts.put("distinct", g.stream().mapToLong(k -> k.distinct).max().orElse(0));
            ctx.evidence("entity:" + name, e.confidence, e.reason, facts);
            e.properties.forEach((prop, ref) -> {
                Map<String, Object> pf = new LinkedHashMap<>();
                pf.put("field", ref.field);
                pf.put("consistency", ref.consistency);
                boolean exact = ref.consistency != null && ref.consistency >= ctx.settings().dependencyShare;
                ctx.evidence("property:" + name + "." + prop, exact ? Confidence.HIGH : Confidence.MEDIUM,
                        exact ? "one value per " + name : String.format("one value for %.0f%% of the %s values sampled: nearly determined",
                                100 * ref.consistency, name), pf);
            });
            // the fields the keys determine are the derived entity's now, not the documents' (the key fields stay)
            for (KeyCandidate k : g) {
                // name.keyword determined means name is too: the owner reads the text field, the key its sub-field
                Set<String> determined = k.dependents.keySet().stream().map(Names::logical).collect(Collectors.toSet());
                ctx.draft().entity(k.ownerType).ifPresent(owner ->
                        owner.properties.values().removeIf(ref -> k.dependents.containsKey(ref.field) || determined.contains(Names.logical(ref.field))));
            }
            for (KeyCandidate k : g) {
                // the other way is open too: the key may stay a value of its document's entity
                boolean chosen = "entity".equals(ctx.choice(element(k)));
                ctx.alternative(new Alternative(element(k), "Is " + k.field + " a thing of its own, or a value of " + k.ownerType + "?",
                        "entity", chosen ? Confidence.HIGH : k.confidence)
                        .option("entity", "make " + name + " a Derived entity: one per value of " + k.field + " (" + k.distinct + "), with a relationship from " + k.ownerType)
                        .option("property", "keep " + k.field + " a property of " + k.ownerType));
            }
            for (KeyCandidate k : g) {
                DraftRelation r = new DraftRelation(ctx.namer().relationOfField(k.ownerType, k.field, name), DraftRelation.Kind.FIELD);
                r.pairs.add(new DraftRelation.Pair(k.ownerType, name));
                r.indices.addAll(Arrays.asList(k.index.split(",")));
                r.targetIdField = k.field;
                propOfField.get(k).forEach((field, prop) -> r.redundant.put(prop,
                        new DraftRelation.RedundantRef(field, e.properties.get(prop).type, Collections.singletonList("entityB"))));
                boolean chosen = "entity".equals(ctx.choice(element(k)));
                r.confidence = chosen ? Confidence.HIGH : k.confidence;
                r.reason = k.field + " holds the " + name + " id" + (chosen ? ", as chosen" : "");
                ctx.draft().relations.add(r);
                ctx.evidence("relation:" + r.type, r.confidence, r.reason, Collections.singletonMap("field", k.field));
            }
        }
        linkSetAside(ctx, derived);
    }

    /**
     * A key field set aside (its values look unique in a small index, or nothing marked it) whose sampled values are
     * a Derived entity's ids is a link to it all the same: a service map's destination.domain holds service names.
     */
    private static void linkSetAside(SuggestionContext ctx, Map<DraftEntity, List<KeyCandidate>> derived) {
        Set<String> dependents = new HashSet<>();
        ctx.draft().candidates.forEach(k -> k.dependents.keySet().forEach(f -> dependents.add(k.index + "#" + f)));
        for (KeyCandidate k : ctx.draft().candidates) {
            if (!k.setAside || k.sample.isEmpty() || Names.label(k.field) || dependents.contains(k.index + "#" + k.field)) continue;
            for (Map.Entry<DraftEntity, List<KeyCandidate>> d : derived.entrySet()) {
                if (d.getValue().stream().anyMatch(o -> o.index.equals(k.index) && o.field.equals(k.field))) continue;
                Set<String> ids = new HashSet<>();
                d.getValue().forEach(o -> ids.addAll(o.sample));
                long shared = k.sample.stream().filter(ids::contains).count();
                if (shared < ctx.settings().linkCoverage * k.sample.size()) continue;
                DraftEntity e = d.getKey();
                DraftRelation r = new DraftRelation(ctx.namer().relationOfField(k.ownerType, k.field, e.type), DraftRelation.Kind.FIELD);
                r.pairs.add(new DraftRelation.Pair(k.ownerType, e.type));
                r.indices.addAll(Arrays.asList(k.index.split(",")));
                r.targetIdField = k.field;
                r.confidence = Confidence.MEDIUM;
                r.reason = String.format("%d of the %d sampled values of %s are %s ids", shared, k.sample.size(), k.field, e.type);
                ctx.draft().relations.add(r);
                e.sources.add(k.source());
                Map<String, Object> facts = new LinkedHashMap<>();
                facts.put("field", k.field);
                facts.put("shared", shared);
                facts.put("sampled", k.sample.size());
                ctx.evidence("relation:" + r.type, r.confidence, r.reason, facts);
                k.setAside = false;
                break;
            }
        }
    }

    private static boolean overlaps(SuggestionContext ctx, KeyCandidate a, KeyCandidate b) {
        if (a.sample.isEmpty() || b.sample.isEmpty()) return false;
        long shared = a.sample.stream().filter(b.sample::contains).count();
        return shared >= ctx.settings().valueOverlap * Math.min(a.sample.size(), b.sample.size());
    }

    /** the element a key's alternative is about: the property it is when it isn't an entity */
    static String element(KeyCandidate k) {
        return "property:" + k.ownerType + "." + Names.propertyName(k.field);
    }

    /** a key nothing marks as an entity (or the user kept a property): it stays a property, and may be made an entity */
    private static void offer(SuggestionContext ctx, KeyCandidate k, boolean chosen) {
        String name = ctx.namer().entityOfFields(Collections.singletonList(k.field));
        String element = element(k);
        Alternative a = new Alternative(element, "Is " + k.field + " a thing of its own, or a value of " + k.ownerType + "?", "property",
                chosen ? Confidence.HIGH : Confidence.LOW)
                .option("property", "keep " + k.field + " a property of " + k.ownerType)
                .option("entity", "make " + name + " a Derived entity: one per value of " + k.field + " (" + k.distinct + "), with a relationship from " + k.ownerType);
        ctx.alternative(a);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("distinct", k.distinct);
        facts.put("sample", k.sample.stream().limit(8).collect(Collectors.toList()));
        ctx.evidence(element, chosen ? Confidence.HIGH : Confidence.LOW, chosen ? "kept a property, as chosen" : k.reason + ": kept a property", facts);
    }
}
