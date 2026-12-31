package com.yangdb.fuse.client.export.rdf;

/*-
 * #%L
 * fuse-core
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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.client.export.GraphWriter;
import com.yangdb.fuse.model.ontology.OntologyNameSpace;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AttachedProperty;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.util.Literals;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.rio.helpers.NTriplesUtil;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A graph as RDF, in N-Triples (docs/revival/F48_R2RML_SUBSET.md, "RDF export"). Entities are named by their type and id
 * in the YANG-DB namespace. A relationship with properties is also described by an {@code rdf:Statement}, since a triple
 * has none.
 */
public class NTriplesWriter implements GraphWriter {
    private static final ValueFactory RDF_VALUES = SimpleValueFactory.getInstance();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    @SuppressWarnings("unchecked")
    public void writeGraph(OutputStream outputStream, Assignment g) throws IOException {
        // characters outside ASCII are written as escapes, so the reader's charset does not matter
        Writer out = new OutputStreamWriter(outputStream, StandardCharsets.US_ASCII);
        Map<String, List<Entity>> entities = new HashMap<>();
        for (Entity entity : (Collection<Entity>) g.getEntities()) {
            entities.computeIfAbsent(entity.geteID(), id -> new ArrayList<>()).add(entity);
            IRI subject = instance(entity.geteType(), entity.geteID());
            triple(out, subject, RDF.TYPE, name(entity.geteType()));
            properties(out, subject, entity.getProperties(), entity.getAttachedProperties());
        }
        for (Relationship relationship : (Collection<Relationship>) g.getRelationships()) {
            IRI subject = end(entities, relationship, relationship.geteID1(), relationship.geteTag1());
            IRI predicate = name(relationship.getrType());
            IRI object = end(entities, relationship, relationship.geteID2(), relationship.geteTag2());
            triple(out, subject, predicate, object);
            if (!relationship.getProperties().isEmpty() || !relationship.getAttachedProperties().isEmpty()) {
                IRI statement = instance(relationship.getrType(), relationship.getrID());
                triple(out, statement, RDF.TYPE, RDF.STATEMENT);
                triple(out, statement, RDF.SUBJECT, subject);
                triple(out, statement, RDF.PREDICATE, predicate);
                triple(out, statement, RDF.OBJECT, object);
                properties(out, statement, relationship.getProperties(), relationship.getAttachedProperties());
            }
        }
        out.flush();
    }

    /** an end of a relationship: ids are unique within a type, so entities of two types with one id are told apart by tag */
    private static IRI end(Map<String, List<Entity>> entities, Relationship relationship, String id, String tag) {
        List<Entity> found = entities.getOrDefault(id, List.of());
        if (types(found).size() > 1) {
            found = found.stream().filter(e -> e.geteTag().contains(tag)).collect(Collectors.toList());
        }
        if (types(found).size() != 1) {
            String message = "the type of " + id + ", an end of the relationship " + relationship.getrID()
                    + ", can't be told from this page, so it has no IRI";
            throw new FuseError.FuseErrorException(message, new FuseError.Refusal("RDF export", message));
        }
        return instance(found.get(0).geteType(), id);
    }

    private static List<String> types(List<Entity> entities) {
        return entities.stream().map(Entity::geteType).distinct().collect(Collectors.toList());
    }

    private static void properties(Writer out, IRI subject, Collection<Property> properties, Collection<AttachedProperty> attached) throws IOException {
        for (Property property : properties) {
            value(out, subject, name(property.getpType()), property.getValue());
        }
        for (AttachedProperty property : attached) {
            value(out, subject, name(property.getpName()), property.getValue());
        }
    }

    /** one triple for a value, one for each value of a list, none for null */
    private static void value(Writer out, IRI subject, IRI predicate, Object value) throws IOException {
        if (value instanceof Iterable) {
            for (Object item : (Iterable<?>) value) {
                value(out, subject, predicate, item);
            }
        } else if (value instanceof Object[]) {
            value(out, subject, predicate, Arrays.asList((Object[]) value));
        } else if (value != null) {
            triple(out, subject, predicate, literal(value));
        }
    }

    private static Literal literal(Object value) throws JsonProcessingException {
        if (value instanceof Map) {
            return RDF_VALUES.createLiteral(MAPPER.writeValueAsString(value));
        }
        if (value instanceof BigInteger) {
            return RDF_VALUES.createLiteral((BigInteger) value);
        }
        if (value instanceof BigDecimal) {
            return RDF_VALUES.createLiteral((BigDecimal) value);
        }
        return Literals.createLiteral(RDF_VALUES, value);
    }

    private static void triple(Writer out, IRI subject, IRI predicate, Value object) throws IOException {
        term(out, subject);
        out.write(' ');
        term(out, predicate);
        out.write(' ');
        term(out, object);
        out.write(" .\n");
    }

    /**
     * xsd:string is N-Triples' default and not written. Unicode is escaped here: rdf4j 3.6 writes a character beyond
     * U+FFFF as two surrogates, which N-Triples does not allow.
     */
    private static void term(Writer out, Value value) throws IOException {
        StringBuilder text = new StringBuilder();
        NTriplesUtil.append(value, text, true, false);
        for (int c : text.codePoints().toArray()) {
            out.write(c < 0x80 ? String.valueOf((char) c) : String.format(c > 0xFFFF ? "\\U%08X" : "\\u%04X", c));
        }
    }

    /** a type or property name: an IRI already (an ontology imported from OWL), or a name in the YANG-DB namespace */
    private static IRI name(String name) {
        return RDF_VALUES.createIRI(name.contains("://") ? name : OntologyNameSpace.defaultNameSpace + encode(name));
    }

    private static IRI instance(String type, String id) {
        return RDF_VALUES.createIRI(name(type) + "/" + encode(id));
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
