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
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.impl.LinkedHashModel;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.rio.helpers.StatementCollector;
import org.eclipse.rdf4j.rio.turtle.TurtleParser;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A mapping document that remembers which of its statements were read, so that what the importer does not know is
 * refused instead of dropped.
 */
class R2rmlDocument {
    static final String RR = "http://www.w3.org/ns/r2rml#";
    static final String RML = "http://semweb.mmlab.be/ns/rml#";
    /** the 2023 RML vocabulary, not supported */
    static final String RML_2023 = "http://w3id.org/rml/";

    /** the classes a node of the supported subset may be typed with */
    private static final Set<String> NODE_TYPES = new HashSet<>(Arrays.asList(RR + "TriplesMap", RR + "LogicalTable",
            RR + "BaseTableOrView", RR + "TermMap", RR + "SubjectMap", RR + "PredicateMap", RR + "ObjectMap",
            RR + "PredicateObjectMap", RR + "RefObjectMap", RR + "Join", RML + "LogicalSource"));

    private final Model model = new LinkedHashModel();
    private final Set<Statement> read = new HashSet<>();

    R2rmlDocument(String turtle) {
        TurtleParser parser = new TurtleParser();
        parser.setRDFHandler(new StatementCollector(model));
        try {
            parser.parse(new StringReader(turtle), "http://yangdb.org/mapping/");
        } catch (RDFParseException e) {
            throw new IllegalArgumentException("the mapping is not valid Turtle: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static IRI rr(String name) {
        return SimpleValueFactory.getInstance().createIRI(RR, name);
    }

    static IRI rml(String name) {
        return SimpleValueFactory.getInstance().createIRI(RML, name);
    }

    /** the nodes with any of these properties, or typed rr:TriplesMap */
    Set<Resource> triplesMaps() {
        Set<Resource> maps = new LinkedHashSet<>();
        for (Statement s : model) {
            if (s.getPredicate().getNamespace().equals(RML_2023)) {
                throw new IllegalArgumentException("the vocabulary " + RML_2023 + " is not supported; use " + RR + " and " + RML);
            }
            boolean typed = s.getPredicate().equals(RDF.TYPE) && s.getObject().equals(rr("TriplesMap"));
            if (typed || s.getPredicate().equals(rr("logicalTable")) || s.getPredicate().equals(rml("logicalSource"))
                    || s.getPredicate().equals(rr("subjectMap")) || s.getPredicate().equals(rr("subject"))) {
                maps.add(s.getSubject());
            }
        }
        return maps;
    }

    /** the values of a property, now read */
    List<Value> all(Resource node, IRI property) {
        Model found = model.filter(node, property, null);
        read.addAll(found);
        return found.stream().map(Statement::getObject).collect(Collectors.toList());
    }

    /** the value of a property that may be given once, or null */
    Value one(Resource node, IRI property) {
        List<Value> values = all(node, property);
        if (values.size() > 1) {
            throw new IllegalArgumentException(term(property) + " is given " + values.size() + " times");
        }
        return values.isEmpty() ? null : values.get(0);
    }

    Value required(Resource node, IRI property) {
        Value value = one(node, property);
        if (value == null) {
            throw new IllegalArgumentException(term(property) + " is missing");
        }
        return value;
    }

    Resource node(Value value, IRI property) {
        if (!(value instanceof Resource)) {
            throw new IllegalArgumentException(term(property) + " is the value " + value + ", not a node");
        }
        return (Resource) value;
    }

    /** rdfs:label and rdfs:comment say nothing about the data: read, and returned as notes */
    List<String> annotations() {
        List<String> notes = new ArrayList<>();
        for (IRI property : new IRI[]{RDFS.LABEL, RDFS.COMMENT}) {
            for (Statement s : model.filter(null, property, null)) {
                read.add(s);
                notes.add("not used: " + term(property) + " " + s.getObject() + " on " + name(s.getSubject()));
            }
        }
        return notes;
    }

    /** the statements nothing has read, each as a refusal */
    List<String> unread() {
        List<String> refusals = new ArrayList<>();
        for (Statement s : model) {
            boolean vocabularyType = s.getPredicate().equals(RDF.TYPE) && NODE_TYPES.contains(s.getObject().stringValue());
            if (!vocabularyType && !read.contains(s)) {
                refusals.add(name(s.getSubject()) + ": " + term(s.getPredicate()) + " " + term(s.getObject())
                        + " is not supported here");
            }
        }
        return refusals;
    }

    /** the node's IRI, or that of the node a blank node belongs to */
    String name(Resource node) {
        Resource at = node;
        Set<Resource> seen = new HashSet<>();
        while (!(at instanceof IRI) && seen.add(at)) {
            Set<Resource> owners = model.filter(null, null, at).subjects();
            if (owners.isEmpty()) {
                break;
            }
            at = owners.iterator().next();
        }
        return at instanceof IRI ? "<" + at + ">" : "a triples map without a name";
    }

    static String term(Value value) {
        if (value instanceof IRI) {
            IRI iri = (IRI) value;
            switch (iri.getNamespace()) {
                case RR: return "rr:" + iri.getLocalName();
                case RML: return "rml:" + iri.getLocalName();
                case RDF.NAMESPACE: return "rdf:" + iri.getLocalName();
                case RDFS.NAMESPACE: return "rdfs:" + iri.getLocalName();
                default: return "<" + iri + ">";
            }
        }
        return value instanceof Resource ? "[...]" : value.toString();
    }
}
