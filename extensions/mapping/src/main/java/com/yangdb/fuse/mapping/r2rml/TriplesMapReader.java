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

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import static com.yangdb.fuse.mapping.r2rml.R2rmlDocument.*;

/** Reads the triples maps of the supported subset. What it can't read is added to {@code problems}. */
class TriplesMapReader {
    private static final String JSON_PATH = "http://semweb.mmlab.be/ns/ql#JSONPath";
    /** a name OpenSearch accepts for an index */
    private static final Pattern INDEX_NAME = Pattern.compile("[^A-Z\\s\"*\\\\<>|,/?#:_+-][^A-Z\\s\"*\\\\<>|,/?#:]*");
    /** what an "indices" entry may name: an index or a pattern */
    private static final Pattern INDEX_PATTERN = Pattern.compile("[^A-Z\\s\"\\\\<>|,/?#:_+-][^A-Z\\s\"\\\\<>|,/?#:]*");
    /** a JSONPath reference that is a plain path */
    private static final Pattern PLAIN_PATH = Pattern.compile("[^\\s\\[\\]*?()'\"$.]+(\\.[^\\s\\[\\]*?()'\"$.]+)*");
    private static final Map<IRI, String> TYPES = new HashMap<>();

    static {
        type("string", XSD.STRING, XSD.BOOLEAN);
        type("int", XSD.INT, XSD.SHORT, XSD.BYTE, XSD.UNSIGNED_SHORT, XSD.UNSIGNED_BYTE);
        type("long", XSD.LONG, XSD.UNSIGNED_INT, XSD.INTEGER, XSD.POSITIVE_INTEGER, XSD.NEGATIVE_INTEGER,
                XSD.NON_NEGATIVE_INTEGER, XSD.NON_POSITIVE_INTEGER);
        type("float", XSD.FLOAT);
        type("double", XSD.DOUBLE, XSD.DECIMAL);
        type("date", XSD.DATE, XSD.DATETIME);
    }

    private static void type(String type, IRI... datatypes) {
        for (IRI datatype : datatypes) {
            TYPES.put(datatype, type);
        }
    }

    private final R2rmlDocument doc;
    private final Map<String, String> indices;
    private final List<String> problems;

    TriplesMapReader(R2rmlDocument doc, Map<String, String> indices, List<String> problems) {
        this.doc = doc;
        this.indices = indices;
        this.problems = problems;
    }

    TriplesMap read(Resource node) {
        TriplesMap map = new TriplesMap(node);
        attempt(node, () -> {
            UnaryOperator<String> toField = source(map);
            Set<Value> classes = new LinkedHashSet<>();
            attempt(node, () -> subject(map, classes, toField));
            for (Value pom : doc.all(node, rr("predicateObjectMap"))) {
                attempt(node, () -> predicateObject(map, doc.node(pom, rr("predicateObjectMap")), classes, toField));
            }
            if (classes.size() != 1 || !(classes.iterator().next() instanceof IRI)) {
                throw new IllegalArgumentException(classes.isEmpty()
                        ? "it has no rr:class (nor a constant rdf:type): the entity type is not known"
                        : "its class must be one IRI, not " + classes);
            }
            map.type = (IRI) classes.iterator().next();
        });
        return map;
    }

    /** a refusal is recorded and reading goes on, so that one answer lists them all */
    private void attempt(Resource node, Runnable step) {
        try {
            step.run();
        } catch (IllegalArgumentException e) {
            problems.add(doc.name(node) + ": " + e.getMessage());
        }
    }

    /** the table or source and its index; returns what a column name (or reference) of it means as a field */
    private UnaryOperator<String> source(TriplesMap map) {
        Value table = doc.one(map.node, rr("logicalTable"));
        if (table != null) {
            Resource node = doc.node(table, rr("logicalTable"));
            if (doc.one(node, rr("sqlQuery")) != null) {
                throw new IllegalArgumentException("rr:sqlQuery is not supported: the engine does not run SQL."
                        + " Map the table, or index the query's result and map that");
            }
            map.table = unquoted(text(node, rr("tableName")));
            map.rows = map.table;
            attempt(map.node, () -> map.index = index(map.table));
            return TriplesMapReader::unquoted;
        }
        Resource node = doc.node(doc.required(map.node, rml("logicalSource")), rml("logicalSource"));
        map.table = text(node, rml("source"));
        Value formulation = doc.required(node, rml("referenceFormulation"));
        if (!formulation.stringValue().equals(JSON_PATH)) {
            throw new IllegalArgumentException("rml:referenceFormulation " + term(formulation) + " is not supported, only ql:JSONPath");
        }
        String iterator = doc.one(node, rml("iterator")) == null ? "$" : text(node, rml("iterator"));
        if (!iterator.equals("$") && !indices.containsKey(map.table)) {
            throw new IllegalArgumentException("rml:iterator \"" + iterator + "\" selects items inside " + map.table
                    + ". If an index holds one document per item, name it in \"indices\"");
        }
        map.rows = map.table + " " + iterator;
        attempt(map.node, () -> map.index = index(map.table));
        return TriplesMapReader::path;
    }

    private String index(String table) {
        if (indices.containsKey(table)) {
            String index = indices.get(table);
            if (index == null || !INDEX_PATTERN.matcher(index).matches()) {
                throw new IllegalArgumentException("\"indices\" gives " + table + " the index \"" + index + "\", which can't be an index name or pattern");
            }
            return index;
        }
        if (!INDEX_NAME.matcher(table).matches()) {
            throw new IllegalArgumentException("\"" + table + "\" can't be an index name; say which index holds it in \"indices\"");
        }
        return table;
    }

    private void subject(TriplesMap map, Set<Value> classes, UnaryOperator<String> toField) {
        if (doc.one(map.node, rr("subject")) != null) {
            throw new IllegalArgumentException("a constant rr:subject is not supported");
        }
        Resource subject = doc.node(doc.required(map.node, rr("subjectMap")), rr("subjectMap"));
        classes.addAll(doc.all(subject, rr("class")));
        termType(subject, "IRI", "a subject");
        if (doc.one(subject, rr("template")) == null) {
            throw new IllegalArgumentException("a subject must be an rr:template with one column");
        }
        map.subject = Template.parse(text(subject, rr("template")), toField);
    }

    private void predicateObject(TriplesMap map, Resource pom, Set<Value> classes, UnaryOperator<String> toField) {
        List<Value> predicates = new ArrayList<>(doc.all(pom, rr("predicate")));
        for (Value predicateMap : doc.all(pom, rr("predicateMap"))) {
            Value constant = doc.one(doc.node(predicateMap, rr("predicateMap")), rr("constant"));
            if (constant == null) {
                throw new IllegalArgumentException("an rr:predicateMap must be an rr:constant");
            }
            predicates.add(constant);
        }
        List<Value> constants = new ArrayList<>(doc.all(pom, rr("object")));
        List<Resource> objects = new ArrayList<>();
        for (Value objectMap : doc.all(pom, rr("objectMap"))) {
            Resource object = doc.node(objectMap, rr("objectMap"));
            Value constant = doc.one(object, rr("constant"));
            if (constant != null) {
                constants.add(constant);
            } else {
                objects.add(object);
            }
        }
        if (predicates.isEmpty() || constants.isEmpty() && objects.isEmpty()) {
            throw new IllegalArgumentException("an rr:predicateObjectMap needs a predicate and an object");
        }
        for (Value p : predicates) {
            if (!(p instanceof IRI)) {
                throw new IllegalArgumentException("the predicate " + p + " is not an IRI");
            }
            IRI predicate = (IRI) p;
            if (predicate.equals(RDF.TYPE)) {
                if (!objects.isEmpty()) {
                    throw new IllegalArgumentException("an rdf:type read from the data is not supported: a class must be a constant");
                }
                classes.addAll(constants);
            } else if (!constants.isEmpty()) {
                throw new IllegalArgumentException("the constant object " + term(constants.get(0)) + " of " + term(predicate)
                        + " is not supported: the engine reads stored values");
            } else {
                for (Resource object : objects) {
                    object(map, predicate, object, toField);
                }
            }
        }
    }

    private void object(TriplesMap map, IRI predicate, Resource object, UnaryOperator<String> toField) {
        TriplesMap.Reference reference = new TriplesMap.Reference(predicate);
        Value parent = doc.one(object, rr("parentTriplesMap"));
        if (parent != null) {
            reference.parent = doc.node(parent, rr("parentTriplesMap"));
            Value join = doc.one(object, rr("joinCondition"));
            if (join != null) {
                Resource condition = doc.node(join, rr("joinCondition"));
                reference.field = toField.apply(text(condition, rr("child")));
                reference.parentField = toField.apply(text(condition, rr("parent")));
            }
            map.references.add(reference);
        } else if (doc.one(object, rr("template")) != null) {
            termType(object, "IRI", "the template object of " + term(predicate));
            reference.template = Template.parse(text(object, rr("template")), toField);
            reference.field = reference.template.field;
            map.references.add(reference);
        } else {
            termType(object, "Literal", "the column object of " + term(predicate));
            Value datatype = doc.one(object, rr("datatype"));
            if (datatype != null && !TYPES.containsKey(datatype)) {
                throw new IllegalArgumentException("rr:datatype " + term(datatype) + " of " + term(predicate) + " has no ontology type");
            }
            IRI column = doc.one(map.node, rr("logicalTable")) != null ? rr("column") : rml("reference");
            TriplesMap.Column value = new TriplesMap.Column(toField.apply(text(object, column)), TYPES.get(datatype));
            if (map.properties.putIfAbsent(predicate, value) != null) {
                throw new IllegalArgumentException(term(predicate) + " is mapped twice: a property is read from one field");
            }
        }
    }

    private void termType(Resource node, String supported, String what) {
        Value termType = doc.one(node, rr("termType"));
        if (termType != null && !termType.equals(rr(supported))) {
            throw new IllegalArgumentException(what + " with rr:termType " + term(termType) + " is not supported, only rr:" + supported);
        }
    }

    private String text(Resource node, IRI property) {
        Value value = doc.required(node, property);
        if (!(value instanceof Literal) || value.stringValue().isEmpty()) {
            throw new IllegalArgumentException(term(property) + " must be a text, not " + term(value));
        }
        return value.stringValue();
    }

    /** a delimited SQL identifier is the name between its quotes; another name is used as it is written */
    private static String unquoted(String name) {
        return name.length() > 2 && name.startsWith("\"") && name.endsWith("\"")
                ? name.substring(1, name.length() - 1).replace("\"\"", "\"") : name;
    }

    private static String path(String reference) {
        String path = reference.startsWith("$.") ? reference.substring(2) : reference;
        if (!PLAIN_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("the reference \"" + reference + "\" is not a plain path such as address.city");
        }
        return path;
    }
}
