package com.yangdb.fuse.unipop.schemaProviders;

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

import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;

import java.util.Optional;

/**
 * ROADMAP F51.1: the vertex schema of a Filter entity, the documents of its base entity that match a query. It has
 * the base's indices, id field and property fields; its constraint is the base's ANDed with the query
 * ({@link FilterQueryP}). A document of the base has two vertex schemas, so the type of a document read back comes
 * from the label that was searched for, not from the document (see {@code VertexSchemaLabels}).
 */
public class FilterVertexSchema extends GraphVertexSchema.Impl {
    public FilterVertexSchema(String label, String base, org.opensearch.index.query.QueryBuilder query,
                              GraphElementConstraint constraint, Optional<GraphElementRouting> routing,
                              Optional<IndexPartitions> indexPartitions, Iterable<GraphElementPropertySchema> properties,
                              Optional<String> idField) {
        super(label, constraint, routing, indexPartitions, properties, idField);
        this.base = base;
        this.query = query;
    }

    @Override
    public Optional<String> getFilterOf() {
        return Optional.of(this.base);
    }

    /** the parsed query the base's documents must match */
    public org.opensearch.index.query.QueryBuilder getQuery() {
        return this.query;
    }

    private final String base;
    private final org.opensearch.index.query.QueryBuilder query;
}
