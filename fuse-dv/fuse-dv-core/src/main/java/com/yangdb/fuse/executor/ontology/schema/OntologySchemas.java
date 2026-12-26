package com.yangdb.fuse.executor.ontology.schema;

/*-
 * #%L
 * fuse-dv-core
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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.typesafe.config.Config;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import javaslang.collection.Stream;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves, by ontology name, everything the loaders and the initiator need to work with that ontology: the ontology,
 * its index provider (the registered one, or one generated from the ontology with static index partitioning), its
 * graph element schema and its raw schema (KNOWN_ISSUES L6, ROADMAP F21.1).
 * <p>
 * Before this, those components were built once for the configured {@code assembly} ontology and ignored the
 * ontology a request named, so an ontology registered at runtime could be listed but not initialised, loaded or
 * queried. Results are cached per name and rebuilt when the ontology is registered again.
 */
@Singleton
public class OntologySchemas {
    @Inject
    public OntologySchemas(Config config, OntologyProvider ontologyProvider, IndexProviderFactory indexProviderFactory) {
        this.assembly = config.hasPath("assembly") ? config.getString("assembly") : null;
        this.ontologyProvider = ontologyProvider;
        this.indexProviderFactory = indexProviderFactory;
    }

    /** the configured assembly ontology's name */
    public String assembly() {
        return assembly;
    }

    /** true for the assembly ontology, and for no ontology at all (callers that don't name one) */
    public boolean isAssembly(String ontology) {
        return ontology == null || ontology.equals(assembly);
    }

    public Ontology ontology(String name) {
        return ontologyProvider.get(name).orElseThrow(() -> new FuseError.FuseErrorException(
                new FuseError("No Ontology present for name", "No Ontology present for name " + name)));
    }

    public Ontology.Accessor accessor(String name) {
        return entry(name).accessor;
    }

    public IndexProvider indexProvider(String name) {
        return entry(name).indexProvider;
    }

    public GraphElementSchemaProvider schemaProvider(String name) {
        return entry(name).schemaProvider;
    }

    public RawSchema rawSchema(String name) {
        return entry(name).rawSchema;
    }

    /**
     * Q87: why a query on the ontology searched an index that does not exist: no index provider is registered, so the
     * engine generated one with an index per type, or the registered one maps the types to an index that is not there
     */
    public FuseError.Refusal missingIndex(String name, String index) {
        List<String> types = typesIn(schemaProvider(name), index);
        String of = types.isEmpty() ? "" : " for " + String.join(", ", types);
        return new FuseError.Refusal("Missing index", indexProviderFactory.get(name).isPresent()
                ? "index " + index + " does not exist; the index provider of ontology " + name + " names it" + of
                : "no index provider is registered for ontology " + name + "; the engine searched index " + index + of
                        + ", which does not exist");
    }

    /** the entity types stored in the index, else the relationship types */
    private static List<String> typesIn(GraphElementSchemaProvider schema, String index) {
        List<String> entities = Stream.ofAll(schema.getVertexLabels())
                .filter(label -> Stream.ofAll(schema.getVertexSchemas(label)).exists(s -> isIn(s, index))).toJavaList();
        return !entities.isEmpty() ? entities : Stream.ofAll(schema.getEdgeLabels())
                .filter(label -> Stream.ofAll(schema.getEdgeSchemas(label)).exists(s -> isIn(s, index))).toJavaList();
    }

    private static boolean isIn(GraphElementSchema schema, String index) {
        return schema.getIndexPartitions().isPresent()
                && Stream.ofAll(schema.getIndexPartitions().get().getIndices()).contains(index);
    }

    private Entry entry(String name) {
        Ontology ontology = ontology(name);
        Optional<IndexProvider> registered = indexProviderFactory.get(name);
        Entry entry = cache.get(name);
        // rebuilt when the ontology is registered again, or an index provider is registered for it (F21)
        if (entry == null || entry.ontology != ontology || (registered.isPresent() && entry.indexProvider != registered.get())) {
            entry = new Entry(ontology, registered.orElseGet(() -> IndexProvider.Builder.generate(ontology)));
            cache.put(name, entry);
        }
        return entry;
    }

    private static final class Entry {
        final Ontology ontology;
        final Ontology.Accessor accessor;
        final IndexProvider indexProvider;
        final GraphElementSchemaProvider schemaProvider;
        final RawSchema rawSchema;

        Entry(Ontology ontology, IndexProvider indexProvider) {
            this.ontology = ontology;
            this.accessor = new Ontology.Accessor(ontology);
            this.indexProvider = indexProvider;
            this.schemaProvider = new GraphElementSchemaProviderJsonFactory(indexProvider, ontology).get(ontology);
            this.rawSchema = new IndexProviderRawSchema(schemaProvider);
        }
    }

    private final String assembly;
    private final OntologyProvider ontologyProvider;
    private final IndexProviderFactory indexProviderFactory;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
}
