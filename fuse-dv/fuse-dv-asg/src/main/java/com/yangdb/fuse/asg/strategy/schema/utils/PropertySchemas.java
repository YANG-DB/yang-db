package com.yangdb.fuse.asg.strategy.schema.utils;

/*-
 * #%L
 * fuse-dv-asg
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import javaslang.collection.Stream;

import java.util.Collections;
import java.util.Optional;

/**
 * How the property of a query's node is indexed, read from the physical schema.
 */
public final class PropertySchemas {
    private PropertySchemas() {
    }

    /**
     * The property's schema in the node's type or, for a node of several types (a type and its subtypes, F47), in the
     * first of them that has the property: a property is one ontology property with one type, so its fields are named
     * alike in all of them. Empty for a node without a type (e.g. {@code match (p) where p:A OR p:B}), whose conditions
     * stay on the property's own field.
     */
    public static Optional<GraphElementPropertySchema> of(EEntityBase node, String pType, Ontology.Accessor ont,
                                                          GraphElementSchemaProvider schemaProvider) {
        Optional<Property> property = ont.$property(pType);
        if (!property.isPresent()) {
            return Optional.empty();
        }
        // currently supporting a single vertex schema per type
        return Stream.ofAll(types(node))
                .flatMap(type -> Stream.ofAll(schemaProvider.getVertexSchemas(type)).take(1))
                .map(schema -> schema.getProperty(property.get().getName()))
                .find(Optional::isPresent)
                .getOrElse(Optional.empty());
    }

    private static Iterable<String> types(EEntityBase node) {
        if (node instanceof ETyped) {
            return Collections.singleton(((ETyped) node).geteType());
        }
        return node instanceof EUntyped ? ((EUntyped) node).getvTypes() : Collections.emptySet();
    }
}
