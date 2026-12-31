package com.yangdb.fuse.mapping.r2rml;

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

import com.yangdb.fuse.mapping.api.R2rmlRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.core.DraftWriter;
import com.yangdb.fuse.mapping.draft.Draft;
import com.yangdb.fuse.mapping.draft.DraftEntity;
import com.yangdb.fuse.mapping.draft.DraftRelation;
import com.yangdb.fuse.mapping.draft.PropertyRef;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.mapping.spi.FieldInfo;
import com.yangdb.fuse.model.GlobalConstants;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.r2rml.R2rmlDocument.term;

/**
 * An R2RML or RML mapping as an ontology and an index provider (ROADMAP F48). The supported subset, and why the rest is
 * refused, is in docs/revival/F48_R2RML_SUBSET.md. It reads the indices' field types and changes nothing.
 */
public class R2rmlImporter {
    /** a name the ontology can use (Cypher needs backticks for one with a -) */
    private static final Pattern SHORT_NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_-]*");

    private final EvidenceSource evidence;

    public R2rmlImporter(EvidenceSource evidence) {
        this.evidence = evidence;
    }

    /** @throws IllegalArgumentException listing every construct that is not supported */
    public Suggestion read(R2rmlRequest request) {
        if (request.ontology == null || request.ontology.trim().isEmpty() || request.mapping == null) {
            throw new IllegalArgumentException("give the \"ontology\"'s name and the \"mapping\" (Turtle)");
        }
        R2rmlDocument doc = new R2rmlDocument(request.mapping);
        Map<String, String> indices = request.indices == null ? Collections.emptyMap() : request.indices;
        List<String> problems = new ArrayList<>();
        TriplesMapReader reader = new TriplesMapReader(doc, indices, problems);
        List<TriplesMap> maps = doc.triplesMaps().stream().map(reader::read).collect(Collectors.toList());
        List<String> notes = doc.annotations();
        // a triples map that was refused leaves statements unread; those are not problems of their own
        if (problems.isEmpty()) {
            problems.addAll(doc.unread());
        }
        if (problems.isEmpty() && maps.isEmpty()) {
            problems.add("the document has no triples map");
        }
        if (problems.isEmpty()) {
            Set<String> unknown = new TreeSet<>(indices.keySet());
            maps.forEach(m -> unknown.remove(m.table));
            unknown.forEach(t -> problems.add("\"indices\" names " + t + ", which is no table or source of the mapping"));
        }
        refuse(problems);
        Build build = new Build(doc, maps, problems, notes);
        Draft draft = build.draft();
        refuse(problems);

        Suggestion result = new Suggestion();
        result.indices = maps.stream().map(m -> m.index).distinct().collect(Collectors.toList());
        result.notes = notes;
        DraftWriter writer = new DraftWriter();
        result.ontology = writer.ontology(request.ontology, draft, notes);
        result.indexProvider = writer.indexProvider(request.ontology, draft);
        return result;
    }

    private static void refuse(List<String> problems) {
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("the mapping can't be imported: " + String.join("; ", new LinkedHashSet<>(problems)));
        }
    }

    /** the triples maps, all readable, as entities and relationships */
    private class Build {
        private final R2rmlDocument doc;
        private final List<TriplesMap> maps;
        private final List<String> problems;
        private final List<String> notes;
        private final Map<String, String> names = new HashMap<>();
        private final Map<String, String> propertyTypes = new HashMap<>();
        private final Map<String, Map<String, FieldInfo>> fields = new HashMap<>();
        /** the maps whose entities are only read from the documents of a relationship's source */
        private final Set<TriplesMap> derived = new HashSet<>();

        Build(R2rmlDocument doc, List<TriplesMap> maps, List<String> problems, List<String> notes) {
            this.doc = doc;
            this.maps = maps;
            this.problems = problems;
            this.notes = notes;
        }

        Draft draft() {
            Map<TriplesMap.Reference, List<TriplesMap>> targets = new LinkedHashMap<>();
            for (TriplesMap map : maps) {
                for (TriplesMap.Reference reference : map.references) {
                    try {
                        List<TriplesMap> found = targets(map, reference);
                        targets.put(reference, found);
                        found.stream().filter(t -> t != map && t.references.isEmpty() && inline(map, reference, t)).forEach(derived::add);
                    } catch (IllegalArgumentException e) {
                        problems.add(doc.name(map.node) + ": " + term(reference.predicate) + ": " + e.getMessage());
                    }
                }
            }
            refuse(problems);
            Draft draft = new Draft();
            Map<TriplesMap, Map<String, PropertyRef>> properties = new HashMap<>();
            maps.forEach(m -> properties.put(m, properties(m)));
            // a number that is an int in one map and a double in another: every map gets the wider type
            properties.values().forEach(p -> p.forEach((name, ref) -> {
                if (family(ref.type).equals("number")) ref.type = propertyTypes.get(name);
            }));
            subjects();
            maps.stream().collect(Collectors.groupingBy(m -> m.type, LinkedHashMap::new, Collectors.toList()))
                    .forEach((type, group) -> entity(draft, type, group, properties));
            Map<String, String> eventOf = new HashMap<>();
            maps.stream().filter(m -> !derived.contains(m)).forEach(m -> {
                // two patterns may share an index
                Set<String> read = new LinkedHashSet<>(evidence.resolve(Collections.singletonList(m.index)));
                read.add(m.index);
                String other = read.stream().map(i -> eventOf.putIfAbsent(i, doc.name(m.node))).filter(Objects::nonNull).findFirst().orElse(null);
                if (other != null) {
                    problems.add(other + " and " + doc.name(m.node) + " both make one entity of each document of " + m.index
                            + ". A second one is supported only if a relationship of the first points at it in the same table"
                            + " and it has no relationship itself");
                }
            });
            for (TriplesMap map : maps) {
                for (TriplesMap.Reference reference : map.references) {
                    relation(draft, map, reference, targets.get(reference), properties);
                }
            }
            return draft;
        }

        /** the triples maps that make the entities a reference points at, all of one class */
        private List<TriplesMap> targets(TriplesMap map, TriplesMap.Reference reference) {
            if (reference.template != null) {
                List<TriplesMap> found = maps.stream().filter(m -> m.subject.sameIris(reference.template)).collect(Collectors.toList());
                if (found.isEmpty()) {
                    throw new IllegalArgumentException("the template " + reference.template
                            + " is the subject of no triples map: the target's type is not known");
                }
                return found;
            }
            TriplesMap parent = maps.stream().filter(m -> m.node.equals(reference.parent)).findFirst().orElseThrow(() ->
                    new IllegalArgumentException("rr:parentTriplesMap " + doc.name(reference.parent) + " is not a triples map"));
            if (reference.field == null) {
                if (!parent.rows.equals(map.rows)) {
                    throw new IllegalArgumentException("rr:parentTriplesMap of another table needs an rr:joinCondition");
                }
                reference.field = parent.subject.field;
            } else if (!parent.subject.field.equals(reference.parentField)) {
                throw new IllegalArgumentException("the join on the parent's " + reference.parentField
                        + " is not supported: the parent's id is " + parent.subject.field);
            }
            return Collections.singletonList(parent);
        }

        /** in R2RML the same IRI is the same resource, whatever triples map makes it; here an entity has one type and an id */
        private void subjects() {
            for (int i = 0; i < maps.size(); i++) {
                TriplesMap a = maps.get(i);
                for (TriplesMap b : maps.subList(i + 1, maps.size())) {
                    if (a.subject.sameIris(b.subject) && !a.type.equals(b.type)) {
                        problems.add("the subjects " + a.subject + " have two classes, " + term(a.type) + " and " + term(b.type));
                    }
                    if (a.type.equals(b.type) && !a.subject.sameIris(b.subject)) {
                        problems.add("the class " + term(a.type) + " has two subject templates, " + a.subject + " and " + b.subject
                                + ": different resources could have the same id");
                    }
                }
            }
        }

        /** the target's id is read from the same field of the same documents as the reference */
        private boolean inline(TriplesMap map, TriplesMap.Reference reference, TriplesMap target) {
            return target.rows.equals(map.rows) && target.subject.field.equals(reference.field);
        }

        private void entity(Draft draft, IRI type, List<TriplesMap> group, Map<TriplesMap, Map<String, PropertyRef>> properties) {
            TriplesMap first = group.get(0);
            boolean isDerived = derived.containsAll(group);
            if (group.size() > 1 && !isDerived) {
                problems.add("the class " + term(type) + " has " + group.size() + " triples maps; that is supported only when"
                        + " all of them are read from the documents of the relationships that point at them");
                return;
            }
            if (group.stream().map(m -> properties.get(m).keySet()).distinct().count() > 1) {
                problems.add("the triples maps of " + term(type) + " give different properties: an entity would have some of them"
                        + " only when it is reached one way");
                return;
            }
            DraftEntity entity = new DraftEntity(name(type, "an entity type"), isDerived ? DraftEntity.Kind.DERIVED : DraftEntity.Kind.EVENT);
            entity.properties.putAll(properties.get(first));
            if (!isDerived) {
                entity.indices.add(first.index);
                entity.idField = first.subject.field;
            }
            draft.entities.add(entity);
            if (!isDerived) {
                notes.add("each document of " + first.index + " is one " + entity.type + ": documents with the same "
                        + first.subject.field + " are not merged, as rows of one subject are in R2RML; validate checks that it is unique");
            }
            for (TriplesMap m : group) {
                notes.add(entity.type + " is " + term(type) + ", read from " + m.index + "; its id is the value of "
                        + m.subject.field + ", not the IRI " + m.subject);
                topLevel(m, m.subject.field);
            }
        }

        private Map<String, PropertyRef> properties(TriplesMap map) {
            Map<String, PropertyRef> properties = new LinkedHashMap<>();
            map.properties.forEach((predicate, column) -> {
                String name = name(predicate, "a property");
                boolean isId = name.equals(GlobalConstants.ID);
                if (isId && column.field.equals(map.subject.field)) {
                    return; // the entity's id, which every entity has
                }
                if (isId || name.equals(GlobalConstants.TYPE)) {
                    problems.add(doc.name(map.node) + ": the property " + term(predicate) + " would hide the engine's own \"" + name + "\"");
                    return;
                }
                PropertyRef property = new PropertyRef(column.field, type(map, name, column));
                String before = propertyTypes.putIfAbsent(name, property.type);
                if (before != null && !family(before).equals(family(property.type))) {
                    problems.add("the property " + name + " is " + before + " in one triples map and " + property.type + " in another");
                } else if (before != null) {
                    propertyTypes.put(name, wider(before, property.type));
                }
                properties.put(name, property);
            });
            return properties;
        }

        /** the declared type, or without one the index's, as R2RML takes the SQL column's */
        private String type(TriplesMap map, String property, TriplesMap.Column column) {
            Map<String, FieldInfo> known = topLevel(map, column.field);
            if (!property.equals(column.field) && known.containsKey(property)) {
                notes.add("a document of " + map.index + " without " + column.field + " shows its own field " + property
                        + " as the property " + property);
            }
            String stored = known.containsKey(column.field) ? known.get(column.field).ontologyType() : null;
            if (stored == null) {
                notes.add("the type of " + map.index + "." + column.field + " could not be read from the index: "
                        + (column.type == null ? "string" : column.type) + " is used for " + property);
                return column.type == null ? "string" : column.type;
            }
            // xsd:string says nothing about how the text is indexed
            if (column.type == null || column.type.equals("string") && stored.equals("text")) {
                return stored;
            }
            if (!family(column.type).equals(family(stored))) {
                problems.add("the property " + property + " is " + column.type + " in the mapping, but " + map.index + "."
                        + column.field + " is stored as " + stored + "; values are not converted");
            } else if (!column.type.equals(stored)) {
                notes.add("the property " + property + " is " + column.type + " in the mapping, but " + map.index + "."
                        + column.field + " is stored as " + stored + ": " + wider(column.type, stored) + " is used");
            }
            return wider(column.type, stored);
        }

        /** the index's fields; a field inside a nested object is a problem, since plain searches don't see it */
        private Map<String, FieldInfo> topLevel(TriplesMap map, String field) {
            Map<String, FieldInfo> known = fields.computeIfAbsent(map.index, this::fields);
            if (known.containsKey(field) && known.get(field).nestedIn != null) {
                problems.add(map.index + "." + field + " is inside the nested object " + known.get(field).nestedIn + ", which is not supported");
            }
            return known;
        }

        private Map<String, FieldInfo> fields(String index) {
            Map<String, FieldInfo> all = new HashMap<>();
            evidence.resolve(Collections.singletonList(index)).forEach(i -> evidence.fields(i).forEach(all::putIfAbsent));
            return all;
        }

        private void relation(Draft draft, TriplesMap map, TriplesMap.Reference reference, List<TriplesMap> targets,
                              Map<TriplesMap, Map<String, PropertyRef>> properties) {
            DraftRelation relation = new DraftRelation(name(reference.predicate, "a relationship"), DraftRelation.Kind.FIELD);
            if (draft.relation(relation.type).isPresent()) {
                problems.add(term(reference.predicate) + " is mapped twice: a relationship type is read from one field of one table");
                return;
            }
            relation.pairs.add(new DraftRelation.Pair(name(map.type, "an entity type"), name(targets.get(0).type, "an entity type")));
            relation.indices.add(map.index);
            relation.targetIdField = reference.field;
            topLevel(map, reference.field);
            if (derived.contains(targets.get(0))) {
                Optional<TriplesMap> side = targets.stream().filter(t -> inline(map, reference, t)).findFirst();
                if (!side.isPresent()) {
                    problems.add(term(reference.predicate) + " points at " + term(targets.get(0).type) + ", which has no documents of its"
                            + " own, through " + map.index + "." + reference.field + ", and no triples map says what its properties are there");
                    return;
                }
                properties.get(side.get()).forEach((name, ref) -> relation.redundant.put(name, new DraftRelation.RedundantRef(
                        ref.field, ref.type, Collections.singletonList(GlobalConstants.EdgeSchema.DEST))));
            }
            draft.relations.add(relation);
            notes.add(relation.type + " is " + term(reference.predicate));
        }

        /** the last segment of an IRI; the ontology has one namespace, so a name means one IRI and one kind of thing */
        private String name(IRI iri, String kind) {
            String name = iri.getLocalName();
            if (!SHORT_NAME.matcher(name).matches()) {
                problems.add(term(iri) + " does not end in a name the ontology can use");
            }
            String meaning = kind + ", " + term(iri);
            String before = names.putIfAbsent(name, meaning);
            if (before == null && kind.equals("a property")) {
                notes.add(name + " is " + term(iri));
            }
            if (before != null && !before.equals(meaning)) {
                problems.add("the name " + name + " would mean " + before + " and " + meaning);
            }
            return name;
        }

        /** of two number types the one that holds both; otherwise the first */
        private String wider(String a, String b) {
            if (a.equals(b) || !family(a).equals("number")) {
                return a;
            }
            Set<String> both = new HashSet<>(Arrays.asList(a, b));
            return both.contains("float") || both.contains("double") ? "double" : "long";
        }

        private String family(String type) {
            switch (type) {
                case "text": return "string";
                case "int": case "long": case "float": case "double": return "number";
                default: return type;
            }
        }
    }
}
