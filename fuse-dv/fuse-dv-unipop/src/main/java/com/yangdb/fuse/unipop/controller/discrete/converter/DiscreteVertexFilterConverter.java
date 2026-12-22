package com.yangdb.fuse.unipop.controller.discrete.converter;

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
import com.yangdb.fuse.unipop.controller.common.converter.ElementConverter;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteEdge;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import javaslang.Tuple2;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.opensearch.search.SearchHit;
import org.unipop.process.Profiler;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Created by Roman on 11/15/2017.
 */
public class DiscreteVertexFilterConverter implements ElementConverter<SearchHit, Edge> {
    //region Constructor
    public DiscreteVertexFilterConverter(VertexControllerContext context,Profiler profiler) {
        this.context = context;
        this.labels = new VertexSchemaLabels(context.getSchemaProvider());
        // the label filtered for, which may be a Filter entity over the bulk's type (F51.1)
        this.searchedLabels = context.getConstraint().isPresent() ?
                new TraversalValuesByKeyProvider().getValueByKey(context.getConstraint().get().getTraversal(), T.label.getAccessor()) :
                Collections.emptySet();
        this.profiler = profiler;
        context.getStepDescriptor().getDescription()
                .ifPresent(v->this.profiler.get().setCount(v,0));
    }
    //endregion

    //region ElementConverter Implementation
    @Override
    public Iterable<Edge> convert(SearchHit hit) {

        //        ##Es 5 optimization for searchHit deprecated Logger
        //        Map<String, Object> source = SearchHitUtils.convertToMap(hit);
        Map<String, Object> source = new HashMap<>(hit.getSourceAsMap());
        Optional<GraphVertexSchema> schema = this.labels.schemaOf(source.get("type"), hit.getIndex(), this.searchedLabels);
        if (!schema.isPresent()) {
            return Collections.emptyList();
        }
        String label = schema.get().getLabel();
        // an id and properties stored in other document fields (an existing event index, F21)
        Object id = com.yangdb.fuse.unipop.schemaProviders.SchemaFields.id(schema.get(), hit.getId(), source);
        source = new HashMap<>(com.yangdb.fuse.unipop.schemaProviders.SchemaFields.rename(schema.get(), source));
        Vertex contextVertex = context.getVertex(id);
        // same id, different type (Dragon 7 found for Horse 7): not a match. A Filter entity's vertex is reached as its
        // base (relationships store the base's type, F51.1): the base's vertex that passed becomes the Filter entity's
        boolean asFilter = contextVertex != null && schema.get().getFilterOf().map(contextVertex.label()::equals).orElse(false);
        if (contextVertex == null || !(label.equals(contextVertex.label()) || asFilter)) {
            return Collections.emptyList();
        }

        Map<String, Object> contextVertexProperties =
                Stream.ofAll(contextVertex::properties).toJavaMap(property -> new Tuple2<>(property.key(), property.value()));
        contextVertexProperties.putAll(source);

        String stepName = context.getStepDescriptor().getDescription().orElse(label);
        profiler.get().incrementCount(stepName,1);

        DiscreteVertex v = new DiscreteVertex(
                id,
                label,
                context.getGraph(),
                contextVertexProperties);

        // the edge leaves the bulk's vertex (the traverser it continues is keyed by its type and id) and its other end
        // is the vertex under the filtered label
        return Collections.singletonList(new DiscreteEdge(
                v.id(),
                GlobalConstants.Labels.PROMISE_FILTER,
                asFilter ? contextVertex : v,
                v,
                v,
                context.getGraph(),
                Collections.emptyMap()));
    }
    //endregion

    //endregion
    @Override
    public Profiler getProfiler() {
        return this.profiler;
    }

    @Override
    public void setProfiler(Profiler profiler) {
        this.profiler = profiler;
    }

    //region Fields
    private Profiler profiler = Profiler.Noop.instance ;
    private VertexControllerContext context;
    private VertexSchemaLabels labels;
    private java.util.Set<String> searchedLabels;
    //endregion
}
