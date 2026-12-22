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

import com.yangdb.fuse.unipop.controller.common.context.ElementControllerContext;
import com.yangdb.fuse.unipop.controller.common.converter.ElementConverter;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import javaslang.Tuple2;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.T;
import org.opensearch.search.SearchHit;
import org.unipop.process.Profiler;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Created by roman.margolis on 12/09/2017.
 */
public class DiscreteVertexConverter<E extends Element> implements ElementConverter<SearchHit, E> {
    //region Constructors
    public DiscreteVertexConverter(ElementControllerContext context,Profiler profiler) {
        this.context = context;
        this.labels = new VertexSchemaLabels(context.getSchemaProvider());
        // the labels the search was for: a document of a Filter entity's base is that Filter entity when it was searched (F51.1)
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
    public Iterable<E> convert(SearchHit searchHit) {
        Map<String, Object> source = new HashMap<>(searchHit.getSourceAsMap());
        //        ##Es 5 optimization for searchHit deprecated Logger
        //        Map<String, Object> source = SearchHitUtils.convertToMap(searchHit);

        if(searchHit.getScore() > 0){
            source.put("score", searchHit.getScore());
        }

        GraphVertexSchema schema = this.labels.schemaOf(source.get("type"), searchHit.getIndex(), this.searchedLabels).orElseThrow(() ->
                new IllegalStateException("No vertex schema for document " + searchHit.getId() + " in index "
                        + searchHit.getIndex() + ": it has no known type field and its index maps to more than one type"));
        String label = schema.getLabel();
        // an id and properties stored in other document fields (an existing event index, F21)
        Object id = com.yangdb.fuse.unipop.schemaProviders.SchemaFields.id(schema, searchHit.getId(), source);
        source = new HashMap<>(com.yangdb.fuse.unipop.schemaProviders.SchemaFields.rename(schema, source));
        String stepName = context.getStepDescriptor().getDescription().orElse(label);
        profiler.get().incrementCount(stepName,1);
        return Arrays.asList((E)new DiscreteVertex(
                id,
                label,
                context.getGraph(),
                source));
    }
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
    private ElementControllerContext context;
    private VertexSchemaLabels labels;
    private Set<String> searchedLabels;
    //endregion
}
