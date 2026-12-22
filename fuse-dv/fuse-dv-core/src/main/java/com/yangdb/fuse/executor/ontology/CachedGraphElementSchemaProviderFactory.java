package com.yangdb.fuse.executor.ontology;

/*-
 * #%L
 * fuse-dv-core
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

import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;

import java.util.HashMap;
import java.util.Map;

public class CachedGraphElementSchemaProviderFactory implements GraphElementSchemaProviderFactory {
    public static final String schemaProviderFactoryParameter = "CachedGraphElementSchemaProviderFactory.@schemaProviderFactory";

    //region Constructors
    @Inject
    public CachedGraphElementSchemaProviderFactory(
            @Named(schemaProviderFactoryParameter) GraphElementSchemaProviderFactory schemaProviderFactory) {
        this.schemaProviderFactory = schemaProviderFactory;
        this.schemaProviders = new HashMap<>();
        this.sync = new Object();
    }

    /**
     * F51.1: when set, the schema of an ontology is rebuilt when its index provider was registered again since it was
     * built (a changed Filter query takes effect without a restart). Each engine node checks its own provider, per query.
     */
    @Inject(optional = true)
    public void setIndexProviderFactory(IndexProviderFactory indexProviderFactory) {
        this.indexProviderFactory = indexProviderFactory;
    }
    //endregion

    //region GraphElementSchemaProviderFactory Implementation
    @Override
    public GraphElementSchemaProvider get(Ontology ontology) {
        long version = this.indexProviderFactory == null ? 0L : this.indexProviderFactory.version(ontology.getOnt());
        synchronized (this.sync) {
            GraphElementSchemaProvider cached = this.schemaProviders.get(ontology.getOnt());
            Long builtFrom = this.versions.get(ontology.getOnt());
            if (cached == null || builtFrom == null || builtFrom != version) {
                cached = new GraphElementSchemaProvider.Cached(this.schemaProviderFactory.get(ontology));
                this.schemaProviders.put(ontology.getOnt(), cached);
                this.versions.put(ontology.getOnt(), version);
            }
            return cached;
        }
    }
    //endregion

    //region Fields
    private GraphElementSchemaProviderFactory schemaProviderFactory;
    private IndexProviderFactory indexProviderFactory;

    private Map<String, GraphElementSchemaProvider> schemaProviders;
    private final Map<String, Long> versions = new HashMap<>();
    private Object sync;
    //endregion
}
