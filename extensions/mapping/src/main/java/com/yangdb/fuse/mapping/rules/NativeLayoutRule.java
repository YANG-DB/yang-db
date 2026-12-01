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
import com.yangdb.fuse.mapping.draft.Partition;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * YANG-DB's own layout, as its loaders write it:
 * <ul>
 *   <li>relationship indices: documents with {@code entityA.id}, {@code entityB.id}, {@code direction} and
 *   {@code type}; the types are the values of {@code type}, the pairs the {@code entityA.type} / {@code entityB.type}
 *   of the {@code out} documents, the redundant fields the other {@code entityA.*} / {@code entityB.*} fields;</li>
 *   <li>entity indices: documents with a keyword {@code type} and an {@code id};</li>
 *   <li>nested entities: nested objects with their own {@code type} and {@code id};</li>
 *   <li>time partitions: indices that share a name, end in a number and have the same fields
 *   ({@code idx_fire_500} … {@code idx_fire_2000}).</li>
 * </ul>
 */
public class NativeLayoutRule implements SuggestionRule {
    private static final Pattern NUMBERED = Pattern.compile("^(.*?)([-_])(\\d+)$");
    private static final Set<String> RELATION_META = new HashSet<>(Arrays.asList("id", "type", "direction"));

    @Override
    public String name() {
        return "native-layout";
    }

    @Override
    public Phase phase() {
        return Phase.DETECT;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public String description() {
        return "YANG-DB's own layout: entity and relationship indices, time partitions, nested entities";
    }

    @Override
    public void apply(SuggestionContext ctx) {
        // indices that differ only by a number at the end and have the same fields are one partitioned group
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (String index : ctx.draft().indices) {
            if (ctx.draft().claimed.contains(index)) continue;
            Matcher m = NUMBERED.matcher(index);
            String key = m.matches() ? m.group(1) + m.group(2) + "#" + new TreeSet<>(ctx.fields(index).keySet()) : index;
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(index);
        }
        for (List<String> members : groups.values()) {
            Map<String, FieldInfo> f = ctx.fields(members.get(0));
            boolean relation = f.containsKey("entityA.id") && f.containsKey("entityB.id") && f.containsKey("direction") && f.containsKey("type");
            boolean entity = !relation && f.containsKey("type") && f.get("type").isKeyword() && f.containsKey("id");
            if (!relation && !entity) continue;
            ctx.draft().claimed.addAll(members);
            List<String> nonEmpty = members.stream().filter(i -> ctx.count(i) > 0).collect(Collectors.toList());
            if (nonEmpty.isEmpty()) {
                ctx.note(String.join(", ", members) + ": YANG-DB's layout, but empty: its types can't be read");
                continue;
            }
            Partition partition = Partition.STATIC;
            List<String> values = new ArrayList<>(members);
            Matcher m = NUMBERED.matcher(members.get(0));
            if (members.size() > 1 && m.matches()) {
                String prefix = m.group(1);
                String date = f.values().stream().filter(x -> x.nestedIn == null && x.type.startsWith("date") && !x.path.startsWith("entity"))
                        .map(x -> x.path).findFirst().orElse(null);
                partition = Partition.time(date, prefix, prefix + m.group(2) + "%s");
                values = members.stream().map(i -> { Matcher n = NUMBERED.matcher(i); n.matches(); return n.group(3); })
                        .sorted(Comparator.comparingLong(Long::parseLong)).collect(Collectors.toList());
            }
            Set<String> types = new LinkedHashSet<>();
            for (String i : nonEmpty) {
                ctx.evidence().terms(i, "type", 100, Collections.emptyMap()).forEach(b -> types.add(b.keyAsString()));
            }
            if (relation) relations(ctx, f, nonEmpty, types, partition, values);
            else entities(ctx, f, nonEmpty, types, partition, values);
        }
    }

    /**
     * Whether the {@code out} documents hold this side field. The {@code in} copy of a relationship carries the two
     * sides swapped, redundant fields included, so the mapping lists a side's fields under both {@code entityA} and
     * {@code entityB} once the loader fills them (KNOWN_ISSUES Q32); the sides are the {@code out} documents'. A field
     * that can't be aggregated on (no keyword variant) is kept, as before.
     */
    private static boolean onOutDocuments(SuggestionContext ctx, Map<String, FieldInfo> f, List<String> nonEmpty,
                                          FieldInfo x, Map<String, Object> outFilter) {
        String path = x.isAggregatable() ? x.path
                : f.containsKey(x.path + ".keyword") && f.get(x.path + ".keyword").isAggregatable() ? x.path + ".keyword" : null;
        if (path == null) {
            return true;
        }
        for (String i : nonEmpty) {
            if (!ctx.evidence().terms(i, path, 1, outFilter).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void relations(SuggestionContext ctx, Map<String, FieldInfo> f, List<String> nonEmpty, Set<String> types,
                           Partition partition, List<String> values) {
        for (String t : types) {
            DraftRelation r = new DraftRelation(t, DraftRelation.Kind.INDEX);
            r.partition = partition;
            r.indices.addAll(values);
            Map<String, Object> filter = new LinkedHashMap<>();
            filter.put("type", t);
            filter.put("direction", "out");
            for (String i : nonEmpty) {
                for (Bucket b : ctx.evidence().pairs(i, "entityA.type", "entityB.type", 50, filter)) {
                    DraftRelation.Pair p = new DraftRelation.Pair(String.valueOf(b.key), String.valueOf(b.second));
                    if (!r.pairs.contains(p)) r.pairs.add(p);
                }
            }
            // the ends' properties stored with each relationship, and on which side
            Map<String, List<String>> sides = new LinkedHashMap<>();
            for (FieldInfo x : f.values()) {
                if (EventIndexRule.isSubField(x, f)) continue;   // name.keyword: the same value as name
                for (String side : Arrays.asList("entityA", "entityB")) {
                    if (x.path.startsWith(side + ".") && !x.path.endsWith(".id") && !x.path.endsWith(".type") && !"object".equals(x.type)
                            && onOutDocuments(ctx, f, nonEmpty, x, filter)) {
                        sides.computeIfAbsent(x.path.substring(side.length() + 1), k -> new ArrayList<>()).add(side);
                    }
                }
            }
            sides.forEach((name, s) -> {
                String side = s.get(0);
                r.redundant.put(name, new DraftRelation.RedundantRef(name, f.get(side + "." + name).ontologyType(), s));
            });
            for (FieldInfo x : f.values()) {
                if (!x.path.contains(".") && !RELATION_META.contains(x.path) && !x.path.startsWith("entity") && !"object".equals(x.type)) {
                    r.properties.put(x.path, new com.yangdb.fuse.mapping.draft.PropertyRef(x.path, x.ontologyType()));
                }
            }
            // symmetric when both ends are of one type: a guess, not checked against the data (SPEC: open points)
            r.symmetric = !r.pairs.isEmpty() && r.pairs.stream().allMatch(p -> p.a.equals(p.b));
            r.reason = "documents with entityA / entityB / direction: YANG-DB's relationship layout" +
                    (partition.isTime() ? ", split by " + partition.field + " into " + values.size() + " indices" : "");
            ctx.draft().relations.add(r);
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("pairs", r.pairs.stream().map(Object::toString).collect(Collectors.toList()));
            facts.put("partition", partition.kind);
            ctx.evidence("relation:" + t, Confidence.HIGH, r.reason, facts);
        }
    }

    private void entities(SuggestionContext ctx, Map<String, FieldInfo> f, List<String> nonEmpty, Set<String> types,
                          Partition partition, List<String> values) {
        for (String t : types) {
            DraftEntity e = new DraftEntity(t, DraftEntity.Kind.INDEX);
            e.partition = partition;
            e.indices.addAll(values);
            e.idField = "id";
            for (FieldInfo x : f.values()) {
                if (x.nestedIn == null && !x.isNested() && !"object".equals(x.type) && !x.path.equals("id") && !x.path.equals("type")
                        && !EventIndexRule.isSubField(x, f)) {
                    e.property(Names.propertyName(x.path), x.path, x.ontologyType());
                }
            }
            e.reason = "documents with a type and an id: YANG-DB's entity layout";
            ctx.draft().entities.add(e);
            ctx.evidence("entity:" + t, Confidence.HIGH, e.reason, Collections.singletonMap("indices", values));
            for (FieldInfo n : f.values()) {
                if (!n.isNested() || !f.containsKey(n.path + ".id") || !f.containsKey(n.path + ".type")) continue;
                String nt = ctx.namer().entityOfFields(Collections.singletonList(n.path));
                if (!ctx.draft().entity(nt).isPresent()) {
                    DraftEntity ne = new DraftEntity(nt, DraftEntity.Kind.NESTED);
                    ne.partition = Partition.NESTED;
                    ne.indices.add(nt.toLowerCase(Locale.ROOT));
                    ne.nestedIn = t;
                    ne.nestedField = n.path;
                    for (FieldInfo x : f.values()) {
                        String sub = x.path.startsWith(n.path + ".") ? x.path.substring(n.path.length() + 1) : null;
                        if (sub != null && !sub.equals("id") && !sub.equals("type") && !sub.contains(".") && !EventIndexRule.isSubField(x, f)) {
                            ne.property(sub, sub, x.ontologyType());
                        }
                    }
                    ne.reason = "a nested object of " + t + " with its own type and id";
                    ctx.draft().entities.add(ne);
                    ctx.evidence("entity:" + nt, Confidence.HIGH, ne.reason, Collections.singletonMap("field", n.path));
                }
                DraftRelation nr = new DraftRelation("Has" + nt, DraftRelation.Kind.NESTED);
                nr.pairs.add(new DraftRelation.Pair(t, nt));
                nr.partition = Partition.NESTED;
                nr.indices.addAll(values);
                nr.symmetric = true;
                nr.confidence = Confidence.MEDIUM;
                nr.reason = "an entity nested in another; the relationship's name is a guess";
                ctx.draft().relations.add(nr);
                ctx.evidence("relation:" + nr.type, Confidence.MEDIUM, nr.reason, Collections.singletonMap("field", n.path));
            }
        }
    }
}
