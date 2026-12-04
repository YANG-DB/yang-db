package com.yangdb.fuse.dispatcher.gta;

/*-
 * #%L
 * fuse-core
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
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversalSource;

/**
 * Created by benishue on 12-Mar-17.
 */
public class TranslationContext {
    //region Constructors
    public TranslationContext(Ontology.Accessor ont, GraphTraversalSource graphTraversalSource) {
        this.ont = ont;
        this.graphTraversalSource = graphTraversalSource;
    }
    //endregion

    public TranslationContext(Ontology.Accessor ont, GraphTraversalSource graphTraversalSource, Long scoreOrder) {
        this(ont, graphTraversalSource);
        this.scoreOrder = scoreOrder;
    }
    //endregion

    //region Properties
    /** F34.4: empty, or the limit k (-1 for none) of an {@code ORDER BY search.score(n) DESC [LIMIT k]} request */
    public java.util.Optional<Long> getScoreOrder() {
        return java.util.Optional.ofNullable(scoreOrder);
    }

    public Ontology.Accessor getOnt() {
        return ont;
    }

    public GraphTraversalSource getGraphTraversalSource() {
        return this.graphTraversalSource;
    }
    //endregion

    //region Fields
    private Ontology.Accessor ont;
    private GraphTraversalSource graphTraversalSource;
    private Long scoreOrder;
    //endregion
}
