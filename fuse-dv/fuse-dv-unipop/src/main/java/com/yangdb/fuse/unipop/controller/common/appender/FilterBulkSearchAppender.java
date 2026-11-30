package com.yangdb.fuse.unipop.controller.common.appender;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.yangdb.fuse.unipop.controller.common.context.VertexControllerContext;
import com.yangdb.fuse.unipop.controller.search.AggregationBuilder;
import com.yangdb.fuse.unipop.controller.search.QueryBuilder;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalQueryTranslator;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;

/**
 * Created by Elad on 4/30/2017.
 */
public class FilterBulkSearchAppender implements SearchAppender<VertexControllerContext> {
    //region SearchAppender Implementation
    @Override
    public boolean append(SearchBuilder searchBuilder, VertexControllerContext context) {
        Traversal traversal = buildStartVerticesConstraint(context.getBulkVertices(), idField(context));

        QueryBuilder queryBuilder = searchBuilder.getQueryBuilder().seekRoot().query().bool().filter().bool().must();
        AggregationBuilder aggregationBuilder = searchBuilder.getAggregationBuilder().seekRoot();

        TraversalQueryTranslator traversalQueryTranslator = new TraversalQueryTranslator(queryBuilder,aggregationBuilder , false);
        traversalQueryTranslator.visit(traversal);

        return true;
    }
    //endregion

    //region Private Methods
    private Traversal buildStartVerticesConstraint(Iterable<Vertex> vertices, java.util.Optional<String> idField) {
        java.util.List<Object> ids = Stream.ofAll(vertices).map(Element::id).toJavaList();
        // vertices whose id is a document field (an existing event index, ROADMAP F21), not the document _id
        return idField.isPresent() ? __.start().has(idField.get(), P.within(ids)) : __.start().has(T.id, P.within(ids));
    }

    private static java.util.Optional<String> idField(VertexControllerContext context) {
        return com.yangdb.fuse.unipop.schemaProviders.SchemaFields.idField(
                com.yangdb.fuse.unipop.schemaProviders.SchemaFields.vertexSchemas(context.getSchemaProvider(),
                        Stream.ofAll(context.getBulkVertices()).map(Vertex::label).distinct().toJavaList()));
    }
    //endregion
}
