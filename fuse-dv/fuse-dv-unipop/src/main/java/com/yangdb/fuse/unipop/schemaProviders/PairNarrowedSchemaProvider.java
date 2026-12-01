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

import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.structure.Direction;

import java.util.Arrays;
import java.util.Optional;

/**
 * A schema provider in which one relationship type has the schemas of one pair of entity types only.
 * <p>
 * A relationship type may be stored in the documents of several types: {@code HasService} from Span, Log and
 * ServiceMap, each in its own index (KNOWN_ISSUES Q25). Seen from its target, such a type has one edge schema per
 * source type. The search appenders and the edge converter read one schema per (vertex type, direction, relationship
 * type), so a search that starts at the target is run once per pair, each through a provider narrowed to that pair.
 * Every other relationship type, and everything else, comes from the wrapped provider unchanged.
 */
public class PairNarrowedSchemaProvider implements GraphElementSchemaProvider {
    private final GraphElementSchemaProvider provider;
    private final String edgeLabel;
    private final String pair;

    /**
     * @param edgeLabel the relationship type to narrow
     * @param schema    one of its schemas: the pair kept is the entity types of its two ends
     */
    public PairNarrowedSchemaProvider(GraphElementSchemaProvider provider, String edgeLabel, GraphEdgeSchema schema) {
        this.provider = provider;
        this.edgeLabel = edgeLabel;
        this.pair = pairOf(schema);
    }

    /** the entity types at the two ends of a schema, in either order: the key of the pair it belongs to */
    public static String pairOf(GraphEdgeSchema schema) {
        String[] ends = {
                schema.getEndA().flatMap(GraphEdgeSchema.End::getLabel).orElse(""),
                schema.getEndB().flatMap(GraphEdgeSchema.End::getLabel).orElse("")};
        Arrays.sort(ends);
        return ends[0] + "\u0000" + ends[1];
    }

    private Iterable<GraphEdgeSchema> narrow(Iterable<GraphEdgeSchema> schemas) {
        return Stream.ofAll(schemas)
                .filter(s -> !edgeLabel.equals(s.getLabel()) || pair.equals(pairOf(s)))
                .toJavaList();
    }

    @Override
    public Iterable<GraphVertexSchema> getVertexSchemas(String label) {
        return provider.getVertexSchemas(label);
    }

    @Override
    public Iterable<GraphEdgeSchema> getEdgeSchemas(String label) {
        return narrow(provider.getEdgeSchemas(label));
    }

    @Override
    public Iterable<GraphEdgeSchema> getEdgeSchemas(String vertexLabelA, String label) {
        return narrow(provider.getEdgeSchemas(vertexLabelA, label));
    }

    @Override
    public Iterable<GraphEdgeSchema> getEdgeSchemas(String vertexLabelA, Direction direction, String label) {
        return narrow(provider.getEdgeSchemas(vertexLabelA, direction, label));
    }

    @Override
    public Iterable<GraphEdgeSchema> getEdgeSchemas(String vertexLabelA, Direction direction, String label, String vertexLabelB) {
        return narrow(provider.getEdgeSchemas(vertexLabelA, direction, label, vertexLabelB));
    }

    @Override
    public Iterable<GraphVertexSchema> getVertexSchemas() {
        return provider.getVertexSchemas();
    }

    @Override
    public Iterable<GraphEdgeSchema> getEdgeSchemas() {
        return narrow(provider.getEdgeSchemas());
    }

    @Override
    public Iterable<GraphElementPropertySchema> getPropertySchemas() {
        return provider.getPropertySchemas();
    }

    @Override
    public Optional<GraphElementPropertySchema> getPropertySchema(String name) {
        return provider.getPropertySchema(name);
    }

    @Override
    public Iterable<String> getVertexLabels() {
        return provider.getVertexLabels();
    }

    @Override
    public Iterable<String> getEdgeLabels() {
        return provider.getEdgeLabels();
    }

    @Override
    public Iterable<String> getPropertyNames() {
        return provider.getPropertyNames();
    }

    @Override
    public Optional<String> getLabelFieldName() {
        return provider.getLabelFieldName();
    }
}
