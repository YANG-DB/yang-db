package com.yangdb.fuse.executor.ontology.schema;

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
import com.typesafe.config.Config;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.schema.MappingIndexType;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.*;
import com.yangdb.fuse.unipop.schemaProviders.*;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.NestedIndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.TimeSeriesBuckets;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.TimeSeriesIndexPartitions;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.T;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endA;
import static java.util.stream.Stream.concat;

public class GraphElementSchemaProviderJsonFactory implements GraphElementSchemaProviderFactory {

    public static final String KEYWORD = "keyword";
    public static final String TEXT = "text";
    public static final String _ID = GlobalConstants._ID;

    public static final String ID = "id";
    public static final String ENTITY_A = GlobalConstants.EdgeSchema.SOURCE;
    public static final String ENTITY_A_ID = GlobalConstants.EdgeSchema.SOURCE_ID;
    public static final String ENTITY_B = GlobalConstants.EdgeSchema.DEST;
    public static final String ENTITY_B_ID = GlobalConstants.EdgeSchema.DEST_ID;
    public static final String DIRECTION = GlobalConstants.EdgeSchema.DIRECTION;
    public static final String OUT = "out";
    public static final String IN = "in";

    private IndexProvider indexProvider;
    private Ontology.Accessor accessor;
    /** set only by the injected constructor: resolves the index provider of an ontology other than the assembly */
    private IndexProviderFactory indexProviderFactory;

    @Inject
    public GraphElementSchemaProviderJsonFactory(Config config, IndexProviderFactory indexProvider, OntologyProvider ontologyProvider) {
        String assembly = config.getString("assembly");

        this.accessor = new Ontology.Accessor(ontologyProvider.get(assembly).orElseThrow(() ->
                new FuseError.FuseErrorException(new FuseError("No Ontology present for assembly", "No Ontology present for assembly" + assembly))));

        //if no index provider found with assembly name - generate default one accoring to ontology and simple Static Index Partitioning strategy
        this.indexProvider = indexProvider.get(assembly).orElseGet(() ->
                IndexProvider.Builder.generate(accessor.get()));
        this.indexProviderFactory = indexProvider;
    }

    public GraphElementSchemaProviderJsonFactory(IndexProviderFactory indexProviderFactory, Ontology ontology) {
        this.accessor = new Ontology.Accessor(ontology);
        this.indexProvider = indexProviderFactory.get(ontology.getOnt())
                .orElseGet(() -> IndexProvider.Builder.generate(ontology));
    }

    public GraphElementSchemaProviderJsonFactory(IndexProvider indexProvider, Ontology ontology) {
        this.accessor = new Ontology.Accessor(ontology);
        this.indexProvider = indexProvider;
    }

    @Override
    public GraphElementSchemaProvider get(Ontology ontology) {
        // another ontology than the one this factory was built for (an ontology registered at runtime, not the
        // assembly): build its schema from its own index provider (KNOWN_ISSUES L6)
        if (ontology != null && this.indexProviderFactory != null && !ontology.getOnt().equals(this.accessor.name())) {
            IndexProvider provider = this.indexProviderFactory.get(ontology.getOnt())
                    .orElseGet(() -> IndexProvider.Builder.generate(ontology));
            return new GraphElementSchemaProviderJsonFactory(provider, ontology).get(ontology);
        }
        return new GraphElementSchemaProvider.Impl(
                getVertexSchemas(),
                getEdgeSchemas());
    }

    private List<GraphEdgeSchema> getEdgeSchemas() {
        return indexProvider.getRelations().stream()
                .flatMap(r -> generateGraphEdgeSchema(r).stream())
                .collect(Collectors.toList());
    }

    private List<GraphEdgeSchema> generateGraphEdgeSchema(Relation r) {
        if (EventMappings.isField(r)) {
            return generateFieldEdgeSchemas(r);
        }
        MappingIndexType type = MappingIndexType.valueOf(r.getPartition().toUpperCase());
        switch (type) {
            case UNIFIED:
                //todo verify correctness
                return r.getProps().getValues().stream()
                        .flatMap(v -> generateGraphEdgeSchema(r, r.getType(), new StaticIndexPartitions(v)).stream())
                        .collect(Collectors.toList());
            case STATIC:
                return r.getProps().getValues().stream()
                        .flatMap(v -> generateGraphEdgeSchema(r, r.getType(), new StaticIndexPartitions(v)).stream())
                        .collect(Collectors.toList());
            case NESTED:
                return r.getProps().getValues().stream()
                        .flatMap(v -> generateGraphEdgeSchema(r, r.getType(), new NestedIndexPartitions(v)).stream())
                        .collect(Collectors.toList());
            case TIME:
                return generateGraphEdgeSchema(r, r.getType(), new TimeBasedIndexPartitions(r.getProps()));
        }

        return Collections.singletonList(new GraphEdgeSchema.Impl(r.getType(),
                new StaticIndexPartitions(r.getProps().getValues().isEmpty() ? r.getType() : r.getProps().getValues().get(0))));
    }


    private List<GraphVertexSchema> getVertexSchemas() {
        return indexProvider.getEntities().stream()
                .flatMap(e -> generateGraphVertexSchema(e).stream())
                .collect(Collectors.toList());
    }

    /**
     * A {@code Field} relationship (ROADMAP F21): stored once, in the document of the pair's source entity (end A,
     * the document itself), with the target's id in {@code targetIdField} (end B) and the target's properties in the
     * {@code entityB} redundant fields. {@code Application {endA, endB}} makes the one schema usable from both ends.
     */
    private List<GraphEdgeSchema> generateFieldEdgeSchemas(Relation r) {
        List<EPair> pairs = getEdgeSchemaOntologyPairs(r.getType()).orElseThrow(() -> new FuseError.FuseErrorException(
                new FuseError("Schema generation exception", "No edges pairs are found for given relation name " + r.getType())));
        String targetIdField = EventMappings.targetIdField(r);
        List<GraphRedundantPropertySchema> targetProperties = r.getRedundant(GlobalConstants.EdgeSchema.DEST).stream()
                .map(red -> new GraphRedundantPropertySchema.Impl(red.getName(), red.getRedundantName(), red.getType()))
                .collect(Collectors.toList());
        return pairs.stream().map(pair -> {
            // a pair reads its source's indices only: a type stored in several types' documents (HasService from spans
            // and logs, Q25) lists all their indices, and the source's id field alone may not tell them apart (logs
            // carry spanId too). Indices the relation names that the source doesn't keep the relation's whole list
            StaticIndexPartitions partitions = new StaticIndexPartitions(pairIndices(r, pair));
            GraphElementConstraint sourceConstraint = indexProvider.getEntity(pair.geteTypeA())
                    .filter(EventMappings::isEvent)
                    .map(source -> (GraphElementConstraint) new GraphElementConstraint.Impl(
                            __.has(EventMappings.idField(source), new org.unipop.process.predicate.ExistsP<>())))
                    .orElseGet(() -> new GraphElementConstraint.Impl(__.has(T.label, pair.geteTypeA())));
            // the source's id: its Event idField, else the document _id
            String sourceIdField = indexProvider.getEntity(pair.geteTypeA()).filter(EventMappings::isEvent)
                    .map(EventMappings::idField).orElse(GlobalConstants._ID);
            return (GraphEdgeSchema) new GraphEdgeSchema.Impl(
                    r.getType(),
                    sourceConstraint,
                    Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(sourceIdField), Optional.of(pair.geteTypeA()),
                            Collections.emptyList(), Optional.empty(), Optional.of(partitions))),
                    Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(targetIdField), Optional.of(pair.geteTypeB()),
                            targetProperties, Optional.empty(), Optional.empty())),
                    Direction.OUT,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(partitions),
                    Collections.emptyList(),
                    new HashSet<>(Arrays.asList(GraphEdgeSchema.Application.endA, GraphEdgeSchema.Application.endB)));
        }).collect(Collectors.toList());
    }

    /** the relation's indices that hold the pair's source entity, or all of them when none is listed for it */
    private List<String> pairIndices(Relation r, EPair pair) {
        List<String> all = r.getProps().getValues();
        List<String> source = indexProvider.getEntity(pair.geteTypeA())
                .filter(EventMappings::isEvent)
                .map(e -> e.getProps().getValues())
                .orElse(Collections.emptyList());
        List<String> own = all.stream().filter(source::contains).collect(Collectors.toList());
        return own.isEmpty() ? all : own;
    }

    private List<GraphVertexSchema> generateGraphVertexSchema(Entity e) {
        // an entity with no documents of its own (F21): no vertex schema, it is reached through Field relationships
        if (EventMappings.isDerived(e)) {
            return Collections.emptyList();
        }
        // one vertex per document of an existing index; matched by a field every document has, not by a type field
        if (EventMappings.isEvent(e)) {
            // the vertex id is the idField's value; renamed properties ("fields") search and read their own fields
            Map<String, String> fields = EventMappings.fields(e);
            List<GraphElementPropertySchema> properties = getGraphElementPropertySchemas(e.getType()).stream()
                    .map(p -> fields.containsKey(p.getName()) ?
                            new GraphElementPropertySchema.Field(p.getName(), p.getType(), fields.get(p.getName())) : p)
                    .collect(Collectors.toList());
            return Collections.singletonList(new GraphVertexSchema.Impl(
                    e.getType(),
                    new GraphElementConstraint.Impl(__.has(EventMappings.idField(e), new org.unipop.process.predicate.ExistsP<>())),
                    Optional.empty(),
                    Optional.of(new StaticIndexPartitions(e.getProps().getValues())),
                    properties,
                    Optional.of(EventMappings.idField(e))));
        }
        MappingIndexType type = MappingIndexType.valueOf(e.getPartition().toUpperCase());
        switch (type) {
            case UNIFIED:
                //todo verify correctness
                return e.getProps().getValues().stream()
                        .map(v -> new GraphVertexSchema.Impl(
                                e.getType(),
                                new StaticIndexPartitions(v),
                                getGraphElementPropertySchemas(e.getType())))
                        .collect(Collectors.toList());
            case NESTED:
                return e.getProps().getValues().stream()
                        .map(v -> new GraphVertexSchema.Impl(
                                e.getType(),
                                new NestedIndexPartitions(v),
                                getGraphElementPropertySchemas(e.getType())))
                        .collect(Collectors.toList());
            case STATIC:
                return e.getProps().getValues().stream()
                        .map(v -> new GraphVertexSchema.Impl(
                                e.getType(),
                                new StaticIndexPartitions(v),
                                getGraphElementPropertySchemas(e.getType())))
                        .collect(Collectors.toList());
            case TIME:
                return e.getProps().getValues().stream()
                        .map(v -> new GraphVertexSchema.Impl(
                                e.getType(),
                                new TimeBasedIndexPartitions(e.getProps()),
                                getGraphElementPropertySchemas(e.getType())))
                        .collect(Collectors.toList());
        }
        //default - when other partition type is declared
        String v = e.getProps().getValues().isEmpty() ? e.getType() : e.getProps().getValues().get(0);
        return Collections.singletonList(
                new GraphVertexSchema.Impl(
                        e.getType(),
                        new StaticIndexPartitions(v),
                        getGraphElementPropertySchemas(e.getType())));
    }


    private Optional<List<EPair>> getEdgeSchemaOntologyPairs(String edge) {
        Optional<RelationshipType> relation = accessor.relation(edge);
        return relation.map(RelationshipType::getePairs);
    }

    private List<GraphEdgeSchema> generateGraphEdgeSchema(Relation r, String v, IndexPartitions partitions) {
        Optional<List<EPair>> pairs = getEdgeSchemaOntologyPairs(v);

        if (!pairs.isPresent())
            throw new FuseError.FuseErrorException(new FuseError("Schema generation exception", "No edges pairs are found for given relation name " + v));

        List<EPair> pairList = pairs.get();
        validateSchema(pairList);

        return concat(
                pairList.stream().map(p -> constructEdgeSchema(r, v, partitions, p, Direction.OUT)),
                pairList.stream().map(p -> constructEdgeSchema(r, v, partitions, p, Direction.IN)))
                .collect(Collectors.toList());
    }

    private GraphEdgeSchema.Impl constructEdgeSchema(Relation r, String v, IndexPartitions partitions, EPair p, Direction direction) {
        switch (direction) {
            case IN:
                return new GraphEdgeSchema.Impl(
                        v,
                        new GraphElementConstraint.Impl(__.has(T.label, v)),
                        Optional.of(new GraphEdgeSchema.End.Impl(
                                Collections.singletonList(ENTITY_A_ID),
                                Optional.of(p.geteTypeB()),
                                getGraphRedundantPropertySchemas(ENTITY_B, p.geteTypeB(), r))),
                        Optional.of(new GraphEdgeSchema.End.Impl(
                                Collections.singletonList(ENTITY_B_ID),
                                Optional.of(p.geteTypeA()),
                                getGraphRedundantPropertySchemas(ENTITY_A, p.geteTypeA(), r))),
                        direction,
                        Optional.of(new GraphEdgeSchema.DirectionSchema.Impl(DIRECTION, OUT, IN)),
                        Optional.empty(),
                        Optional.of(partitions),
                        Collections.emptyList(),
                        Stream.of(endA).toJavaSet());
            //Also IN case:
            default:
                return new GraphEdgeSchema.Impl(
                        v,
                        new GraphElementConstraint.Impl(__.has(T.label, v)),
                        Optional.of(new GraphEdgeSchema.End.Impl(
                                Collections.singletonList(ENTITY_A_ID),
                                Optional.of(p.geteTypeA()),
                                getGraphRedundantPropertySchemas(ENTITY_A, p.geteTypeA(), r))),
                        Optional.of(new GraphEdgeSchema.End.Impl(
                                Collections.singletonList(ENTITY_B_ID),
                                Optional.of(p.geteTypeB()),
                                getGraphRedundantPropertySchemas(ENTITY_B, p.geteTypeB(), r))),
                        direction,
                        Optional.of(new GraphEdgeSchema.DirectionSchema.Impl(DIRECTION, OUT, IN)),
                        Optional.empty(),
                        Optional.of(partitions),
                        Collections.emptyList(),
                        Stream.of(endA).toJavaSet());

        }

    }

    /**
     * todo  -verify is we need to examine each side of the pair as an Entity type of  both as relationship type
     * @param pairList
     */
    private void validateSchema(List<EPair> pairList) {
        pairList.forEach(pair -> {
            if ( !(accessor.$element(pair.geteTypeA()).isPresent()) || !(accessor.$element(pair.geteTypeB()).isPresent()))
                throw new FuseError.FuseErrorException(new FuseError("Schema generation exception", " Pair containing " + pair.toString() + " was not matched against the current ontology"));
        });
    }

    private List<GraphElementPropertySchema> getGraphElementPropertySchemas(String type) {
        EntityType entityType = accessor.entity$(type);
        List<GraphElementPropertySchema> elementPropertySchemas = new ArrayList<>();
        entityType.getProperties()
                .stream()
                .filter(v -> accessor.pType(v).isPresent())
                .forEach(v -> {
                    switch (accessor.property$(v).getType()) {
                        case TEXT:
                            elementPropertySchemas.add(new GraphElementPropertySchema.Impl(v, accessor.pType$(v),
                                    //todo add all types of possible analyzers - such as ngram ...
                                    Arrays.asList(new GraphElementPropertySchema.ExactIndexingSchema.Impl(v + "." + KEYWORD))));
                            break;
                        default:
                            elementPropertySchemas.add(new GraphElementPropertySchema.Impl(v, accessor.pType$(v)));
                    }
                });

        return elementPropertySchemas;
    }


    private List<GraphRedundantPropertySchema> getGraphRedundantPropertySchemas(String entitySide, String entityType, Relation rel) {
        List<GraphRedundantPropertySchema> redundantPropertySchemas = new ArrayList<>();
        //verify ontology
        accessor.$element(entityType)
                    .orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("Schema generation exception","No Element in Ontology "+entityType)))
                .getIdField()
                  .forEach(field -> {
                    if (!accessor.$element(entityType).get().fields().contains(field))
                        throw new FuseError.FuseErrorException(new FuseError("Schema generation exception", " Element " + entityType + " not containing " + ID + " metadata property "));
        });
        validateRedundant(entityType, entitySide, rel.getRedundant());
        redundantPropertySchemas.add(new GraphRedundantPropertySchema.Impl(ID, String.format("%s.%s", entitySide, ID), "string"));
        //add all RedundantProperty according to schema
        validateRedundant(entityType, entitySide, rel.getRedundant());
        rel.getRedundant()
                .stream()
                .filter(r -> r.getSide().contains(entitySide))
                .forEach(r -> {
                    redundantPropertySchemas.add(new GraphRedundantPropertySchema.Impl(r.getName(), String.format("%s.%s", entitySide, r.getName()), r.getType()));
                });
        return redundantPropertySchemas;
    }

    private void validateRedundant(String entityType, String entitySide, List<Redundant> redundant) {
        redundant.stream()
                .filter(r -> r.getSide().contains(entitySide))
                .forEach(r -> {
                    if (!accessor.entity(entityType).get().fields().contains(r.getName()))
                        throw new FuseError.FuseErrorException(new FuseError("Schema generation exception", " Entity " + entityType + " not containing " + r.getName() + " property (as redundant ) "));
                });
    }

    /**
     * new GraphEdgeSchema.Impl(
     * "fire",
     * new GraphElementConstraint.Impl(__.has(T.label, "fire")),
     * Optional.of(new GraphEdgeSchema.End.Impl(
     * Collections.singletonList(GlobalConstants.EdgeSchema.SOURCE_ID),
     * Optional.of("Dragon"),
     * Arrays.asList(
     * new GraphRedundantPropertySchema.Impl("id", GlobalConstants.EdgeSchema.DEST_ID, "string"),
     * new GraphRedundantPropertySchema.Impl("type", GlobalConstants.EdgeSchema.DEST_TYPE, "string")
     * ))),
     * Optional.of(new GraphEdgeSchema.End.Impl(
     * Collections.singletonList(GlobalConstants.EdgeSchema.DEST_ID),
     * Optional.of("Dragon"),
     * Arrays.asList(
     * new GraphRedundantPropertySchema.Impl("id", GlobalConstants.EdgeSchema.DEST_ID, "string"),
     * new GraphRedundantPropertySchema.Impl("type", GlobalConstants.EdgeSchema.DEST_TYPE, "string")
     * ))),
     * Direction.OUT,
     * Optional.of(new GraphEdgeSchema.DirectionSchema.Impl(GlobalConstants.EdgeSchema.DIRECTION, "out", "in")),
     * Optional.empty(),
     * Optional.of(new StaticIndexPartitions(Collections.singletonList(FIRE.getName().toLowerCase()))),
     * Collections.emptyList(),
     * Stream.of(endA).toJavaSet())
     */

    public static class TimeBasedIndexPartitions implements TimeSeriesIndexPartitions {
        private Props props;

        TimeBasedIndexPartitions(Props props) {
            this.props = props;
        }


        @Override
        public String getDateFormat() {
            return props.getDateFormat();
        }

        @Override
        public String getIndexPrefix() {
            return props.getPrefix();
        }

        @Override
        public String getIndexFormat() {
            return props.getIndexFormat();
        }

        @Override
        public String getTimeField() {
            return props.getPartitionField();
        }

        @Override
        public String getIndexName(Date date) {
            // the loader parses dates as UTC, so buckets are cut in UTC too
            SimpleDateFormat dateFormat = new SimpleDateFormat(getDateFormat());
            dateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            return TimeSeriesBuckets.bucketOf(getIndices(), getIndexFormat(), dateFormat.format(date)).orElse(null);
        }

        @Override
        public Optional<String> getPartitionField() {
            return Optional.of(getTimeField());
        }

        @Override
        public Iterable<Partition> getPartitions() {
            return Collections.singletonList(() -> TimeSeriesBuckets.sorted(Stream.ofAll(props.getValues())
                    .map(p -> String.format(getIndexFormat(), p))
                    .distinct()
                    .toJavaList(), getIndexFormat()));
        }
    }


}
