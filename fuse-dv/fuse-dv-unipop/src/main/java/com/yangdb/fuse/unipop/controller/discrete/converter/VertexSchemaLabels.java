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

import java.util.*;

/**
 * The vertex schema of a stored document.
 * <ul>
 *   <li>A search for a single type: that type's schema. The searched label decides, because one document can have two
 *       schemas: its entity's and a Filter entity's over it (ROADMAP F51.1).</li>
 *   <li>Otherwise, a document with a {@code type} field: the schema whose {@code has(T.label, type)} constraint matches
 *       it (indices written by YANG-DB's loaders).</li>
 *   <li>A document without one, such as an existing event index (ROADMAP F21): the single vertex schema mapped to the
 *       document's index. An index that maps to more than one type can't be resolved this way.</li>
 * </ul>
 * Filter entities' schemas take no part in the last two: a document is its base entity's, and is a Filter entity only
 * when that was searched for (an untyped {@code (n)} returns the base).
 */
public final class VertexSchemaLabels {
    public VertexSchemaLabels(GraphElementSchemaProvider schemaProvider) {
        this.schemaProvider = schemaProvider;
        Stream.ofAll(schemaProvider.getVertexSchemas()).forEach(schema -> {
            if (schema.getFilterOf().isPresent()) {
                filtersByBase.computeIfAbsent(schema.getFilterOf().get(), base -> new ArrayList<>()).add(schema);
                return;
            }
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

    /** the labels a search was for: a document of a Filter entity's base is that Filter entity when it was (F51.1) */
    public static Set<String> searchedLabels(com.yangdb.fuse.unipop.controller.common.context.ElementControllerContext context) {
        return context.getConstraint().isPresent() ?
                new TraversalValuesByKeyProvider().getValueByKey(context.getConstraint().get().getTraversal(), T.label.getAccessor()) :
                Collections.emptySet();
    }

    /** the schema of a document read without knowing what was searched for: never a Filter entity's */
    public Optional<GraphVertexSchema> schemaOf(Object type, String index) {
        GraphVertexSchema schema = type == null ? null : byType.get(type.toString());
        if (schema == null && index != null) {
            schema = byIndex.get(index);
        }
        return Optional.ofNullable(schema);
    }

    /**
     * the schema of a document returned by a search for {@code searched} labels (empty: unknown). A document whose
     * {@code type} names another entity than the one searched (or its Filter entity's base) keeps its own type.
     */
    public Optional<GraphVertexSchema> schemaOf(Object type, String index, Set<String> searched) {
        if (searched.size() == 1) {
            List<GraphVertexSchema> schemas = Stream.ofAll(schemaProvider.getVertexSchemas(searched.iterator().next())).toJavaList();
            GraphVertexSchema stored = type == null ? null : byType.get(type.toString());
            if (!schemas.isEmpty()) {
                GraphVertexSchema chosen = onIndex(schemas, index);
                if (stored == null || stored.getLabel().equals(chosen.getLabel())
                        || chosen.getFilterOf().equals(Optional.of(stored.getLabel()))) {
                    return Optional.of(chosen);
                }
                return Optional.of(stored);
            }
        }
        Optional<GraphVertexSchema> base = schemaOf(type, index);
        if (searched.isEmpty() || !base.isPresent() || searched.contains(base.get().getLabel())) {
            return base;
        }
        // a Filter entity of the document's base was searched for, the base itself was not
        List<GraphVertexSchema> filters = Stream.ofAll(filtersByBase.getOrDefault(base.get().getLabel(), Collections.emptyList()))
                .filter(filter -> searched.contains(filter.getLabel()))
                .toJavaList();
        if (filters.size() > 1) {
            // the search doesn't say which of their queries the document matched: refuse rather than guess
            throw new IllegalArgumentException("a pattern node typed with several Filter entities of " + base.get().getLabel()
                    + " " + Stream.ofAll(filters).map(GraphVertexSchema::getLabel).toJavaList()
                    + " is not supported; query each of them separately");
        }
        return Optional.of(filters.isEmpty() ? base.get() : filters.get(0));
    }

    /** a type with a schema per index (the loader layout's static partitions): the one of the document's index */
    private static GraphVertexSchema onIndex(List<GraphVertexSchema> schemas, String index) {
        if (schemas.size() == 1 || index == null) {
            return schemas.get(0);
        }
        return Stream.ofAll(schemas)
                .find(schema -> schema.getIndexPartitions().isPresent() &&
                        Stream.ofAll(schema.getIndexPartitions().get().getIndices()).contains(index))
                .getOrElse(schemas.get(0));
    }

    private final GraphElementSchemaProvider schemaProvider;
    private final Map<String, GraphVertexSchema> byType = new HashMap<>();
    private final Map<String, GraphVertexSchema> byIndex = new HashMap<>();
    private final Map<String, Integer> schemasPerIndex = new HashMap<>();
    private final Map<String, List<GraphVertexSchema>> filtersByBase = new HashMap<>();
}
