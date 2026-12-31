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
import org.eclipse.rdf4j.model.Resource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One triples map of the supported subset, as the importer reads it. */
class TriplesMap {
    final Resource node;
    /** the table or source as the mapping names it, and the index that holds it */
    String table;
    String index;
    /** what one row (or item) is: the table, or the source and its iterator. Two of them may be in one index */
    String rows;
    Template subject;
    IRI type;
    /** predicate -> the field its literal is read from */
    final Map<IRI, Column> properties = new LinkedHashMap<>();
    final List<Reference> references = new ArrayList<>();

    TriplesMap(Resource node) {
        this.node = node;
    }

    static class Column {
        final String field;
        /** the ontology type of rr:datatype, or null */
        final String type;

        Column(String field, String type) {
            this.field = field;
            this.type = type;
        }
    }

    /** an object that is another entity: a subject template with a column of this map's table, or a parent triples map */
    static class Reference {
        final IRI predicate;
        /** the field that holds the target's id */
        String field;
        /** rr:template, or null */
        Template template;
        /** rr:parentTriplesMap, or null */
        Resource parent;
        /** rr:parent of the join condition, or null without one */
        String parentField;

        Reference(IRI predicate) {
            this.predicate = predicate;
        }
    }
}
