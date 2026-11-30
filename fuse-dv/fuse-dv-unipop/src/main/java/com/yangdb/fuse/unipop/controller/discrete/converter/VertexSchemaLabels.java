package com.yangdb.fuse.unipop.controller.discrete.converter;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.structure.T;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The vertex schema of a stored document.
 * <ul>
 *   <li>A document with a {@code type} field: the schema whose {@code has(T.label, type)} constraint matches it
 *       (indices written by YANG-DB's loaders).</li>
 *   <li>A document without one, such as an existing event index (ROADMAP F21): the single vertex schema mapped to the
 *       document's index. An index that maps to more than one type can't be resolved this way.</li>
 * </ul>
 */
public final class VertexSchemaLabels {
    public VertexSchemaLabels(GraphElementSchemaProvider schemaProvider) {
        Stream.ofAll(schemaProvider.getVertexSchemas()).forEach(schema -> {
            Stream.ofAll(new TraversalValuesByKeyProvider().getValueByKey(
                    schema.getConstraint().getTraversalConstraint(), T.label.getAccessor()))
                    .headOption()
                    .forEach(type -> byType.put(type, schema));
            if (schema.getIndexPartitions().isPresent()) {
                schema.getIndexPartitions().get().getIndices().forEach(index -> {
                    schemasPerIndex.merge(index, 1, Integer::sum);
                    byIndex.put(index, schema);
                });
            }
        });
        schemasPerIndex.forEach((index, count) -> {
            if (count > 1) byIndex.remove(index);
        });
    }

    public Optional<GraphVertexSchema> schemaOf(Object type, String index) {
        GraphVertexSchema schema = type == null ? null : byType.get(type.toString());
        if (schema == null && index != null) {
            schema = byIndex.get(index);
        }
        return Optional.ofNullable(schema);
    }

    private final Map<String, GraphVertexSchema> byType = new HashMap<>();
    private final Map<String, GraphVertexSchema> byIndex = new HashMap<>();
    private final Map<String, Integer> schemasPerIndex = new HashMap<>();
}
