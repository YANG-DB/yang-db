package com.yangdb.fuse.unipop.controller.common.appender;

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

import com.yangdb.fuse.unipop.controller.common.context.ElementControllerContext;
import com.yangdb.fuse.unipop.controller.common.context.VertexControllerContext;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.SchemaFields;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;

import java.util.*;

/**
 * When a vertex search fetches only some {@code _source} fields, also fetches the fields that hold the vertex id and
 * the requested renamed properties (an existing event index, ROADMAP F21: index-provider {@code idField} and
 * {@code fields}). Runs after the appenders that build the include list; a search that fetches everything is left
 * alone.
 */
public class SchemaFieldsSourceSearchAppender implements SearchAppender<ElementControllerContext> {
    @Override
    public boolean append(SearchBuilder searchBuilder, ElementControllerContext context) {
        if (searchBuilder.getIncludeSourceFields().isEmpty()) {
            return false;
        }
        Set<String> labels = new HashSet<>();
        if (context instanceof VertexControllerContext) {
            Stream.ofAll(((VertexControllerContext) context).getBulkVertices()).map(Vertex::label).forEach(labels::add);
        }
        context.getConstraint().ifPresent(constraint ->
                labels.addAll(new TraversalValuesByKeyProvider().getValueByKey(constraint.getTraversal(), T.label.getAccessor())));
        List<GraphVertexSchema> schemas = SchemaFields.vertexSchemas(context.getSchemaProvider(), labels);
        if (schemas.isEmpty()) {
            return false;
        }
        schemas.forEach(schema -> schema.getIdField().ifPresent(searchBuilder.getIncludeSourceFields()::add));
        Map<String, String> renames = SchemaFields.renames(schemas);
        for (HasContainer select : context.getSelectPHasContainers()) {
            String field = renames.get(select.getKey());
            if (field != null) {
                searchBuilder.getIncludeSourceFields().add(field);
            }
        }
        return true;
    }
}
