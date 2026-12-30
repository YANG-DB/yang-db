package com.yangdb.fuse.executor.ontology.schema.load;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.inject.Inject;
import com.typesafe.config.Config;
import com.yangdb.fuse.dispatcher.driver.IdGeneratorDriver;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.executor.opensearch.ElasticIndexProviderMappingFactory;
import com.yangdb.fuse.executor.ontology.DataTransformer;
import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import com.yangdb.fuse.model.Range;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.Redundant;
import com.yangdb.fuse.model.schema.Relation;
import javaslang.Tuple2;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.transport.client.Client;

import java.io.IOException;
import java.io.Reader;
import java.util.*;
import java.util.function.Consumer;

import static com.yangdb.fuse.executor.opensearch.ElasticIndexProviderMappingFactory.*;
import static com.yangdb.fuse.executor.ontology.DataTransformer.Utils.TYPE;
import static com.yangdb.fuse.executor.ontology.DataTransformer.Utils.sdf;
import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.documentValue;
import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.parseValue;
import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.validateValue;
import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_TYPE;
import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.SOURCE_TYPE;

public class CSVTransformer implements DataTransformer<DataTransformerContext, CSVTransformer.CsvElement> {
    private final Ontology.Accessor accessor;
    private IndexProvider indexProvider;
    private final RawSchema schema;
    private final IdGeneratorDriver<Range> idGenerator;
    private final Client client;
    private final ObjectMapper mapper;

    @Inject
    public CSVTransformer(Config config, OntologyProvider ontology, IndexProviderFactory indexProvider, RawSchema schema, IdGeneratorDriver<Range> idGenerator, Client client) {
        String assembly = config.getString("assembly");
        this.accessor = new Ontology.Accessor(ontology.get(assembly).orElseThrow(
                () -> new FuseError.FuseErrorException(new FuseError("No Ontology present for assembly", "No Ontology present for assembly" + assembly))));

        //if no index provider found with assembly name - generate default one accoring to ontology and simple Static Index Partitioning strategy
        this.indexProvider = indexProvider.get(assembly).orElseGet(() -> IndexProvider.Builder.generate(accessor.get()));

        this.schema = schema;
        this.idGenerator = idGenerator;
        this.client = client;
        this.mapper = new ObjectMapper();

    }

    /** a transformer for one given ontology (not necessarily the assembly), see {@code OntologySchemas} */
    public CSVTransformer(Ontology.Accessor accessor, IndexProvider indexProvider, RawSchema schema, IdGeneratorDriver<Range> idGenerator, Client client) {
        this.accessor = accessor;
        this.indexProvider = indexProvider;
        this.schema = schema;
        this.idGenerator = idGenerator;
        this.client = client;
        this.mapper = new ObjectMapper();
    }

    /** the whole file in one context; {@link #transform(CsvElement, int, Consumer)} reads it a batch at a time */
    @Override
    public DataTransformerContext transform(CSVTransformer.CsvElement data, GraphDataLoader.Directive directive) {
        DataTransformerContext context = new DataTransformerContext(mapper);
        transform(data, Integer.MAX_VALUE, batch -> {
            context.getEntities().addAll(batch.getEntities());
            context.getRelations().addAll(batch.getRelations());
            context.getTransformationResponse().failure(batch.getTransformationResponse().getFailures());
        });
        return context;
    }

    /**
     * Reads the rows one by one and hands them to {@code batches} translated, at most {@code batchRows} rows a batch,
     * so a load holds one batch and not the whole file. A row the parser can't read ends the file: the rows before it
     * are handed on, and the last batch reports the error.
     */
    public void transform(CSVTransformer.CsvElement data, int batchRows, Consumer<DataTransformerContext<Object>> batches) {
        try (CSVParser csvRecords = new CSVParser(data.content(), CSVFormat.DEFAULT
                .withFirstRecordAsHeader()
                .withIgnoreHeaderCase()
                .withTrim())) {
            Iterator<CSVRecord> rows = csvRecords.iterator();
            List<CSVRecord> batch = new ArrayList<>();
            while (true) {
                try {
                    if (!rows.hasNext())
                        break;
                    batch.add(rows.next());
                } catch (IllegalStateException e) {
                    // commons-csv wraps the IOException of a malformed row (an unclosed quote) in an IllegalStateException
                    DataTransformerContext<Object> last = translate(data.label(), batch);
                    last.getTransformationResponse().failure(new FuseError("CSV parse error",
                            String.format("the rows after row %d were not loaded: %s", csvRecords.getRecordNumber(), e.getMessage())));
                    batches.accept(last);
                    return;
                }
                if (batch.size() >= batchRows) {
                    batches.accept(translate(data.label(), batch));
                    batch = new ArrayList<>();
                }
            }
            if (!batch.isEmpty())
                batches.accept(translate(data.label(), batch));
        } catch (IOException e) {
            throw new FuseError.FuseErrorException("Error while building graph Element from csv row ", e);
        }
    }

    /** the documents of {@code dataRecords}: one per entity row, two (in and out) per relation row */
    private DataTransformerContext<Object> translate(String label, List<CSVRecord> dataRecords) {
        DataTransformerContext<Object> context = new DataTransformerContext<>(mapper);
        if (accessor.entity(label).isPresent()) {
            EntityType entityType = accessor.entity$(label);
            dataRecords.forEach(r -> report(context, r, context.withEntity(translate(context, entityType, r.toMap()))));
        } else if (accessor.relation(label).isPresent()) {
            RelationshipType relType = accessor.relation$(label);
            // the declared redundant fields the rows don't carry, read from the entities already loaded (Q32)
            SideSources sides = sideSources(relType, dataRecords);
            //store both sides
            //both sides take the same values from the row, so they fail together: the row is reported for the first
            dataRecords.forEach(r -> report(context, r, context.withRelation(translate(context, relType, r.toMap(), "in", sides))));
            dataRecords.forEach(r -> context.withRelation(translate(context, relType, r.toMap(), "out", sides)));
        }
        return context;
    }

    /** a row that failed translation goes to the load response's Transformation part: its number and the reason (Q62) */
    private static void report(DataTransformerContext<Object> context, CSVRecord row, DocumentBuilder document) {
        if (document.isFailure())
            context.getTransformationResponse().failure(new FuseError(document.getError().getErrorCode(),
                    String.format("row %d was not loaded: %s", row.getRecordNumber(), document.getError().getErrorDescription())));
    }

    /**
     * transform single entity-row into document
     *
     * @param context
     * @param entityType
     * @param node
     * @return
     */
    private DocumentBuilder translate(DataTransformerContext context, EntityType entityType, Map<String, String> node) {
        try {
            ObjectNode element = mapper.createObjectNode();
            Entity entity = indexProvider.getEntity(entityType.geteType())
                    .map(com.yangdb.fuse.executor.ontology.schema.EventMappings::loadable).orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("CSV Transformation Error", "No matching node found with label " + entityType.geteType())));
            //put id (take according to ontology id field mapping or generate UUID of none found)
            StringJoiner joiner = new StringJoiner(".");
            entityType.getIdField().forEach(field -> joiner.add(node.getOrDefault(field, UUID.randomUUID().toString())));
            //put classifiers
            element.put(entityType.idFieldName(), joiner.toString());
            element.put(TYPE, entity.getType());

            //populate fields
            populateMetadataFields(context, node, entity, element);
            populatePropertyFields(context, node, entity, element);
            return new DocumentBuilder(element, joiner.toString(), entity.getType(), Optional.empty());
        } catch (FuseError.FuseErrorException e) {
            return new DocumentBuilder(e.getError());
        }
    }

    /**
     * transform single relation-row into documents (including sideA / sideB proxies)
     *
     * @param context
     * @param relType
     * @param node
     * @return
     */
    private DocumentBuilder translate(DataTransformerContext context, RelationshipType relType, Map<String, String> node, String direction,
                                      SideSources sides) {
        try {
            ObjectNode element = mapper.createObjectNode();
            Relation relation = indexProvider.getRelation(relType.getrType())
                    .orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("CSV Transformation Error", "No matching node found with label " + relType.getrType())));
            //put id (take according to ontology id field mapping or generate UUID of none found)
            StringJoiner joiner = new StringJoiner(".");
            relType.getIdField().forEach(field -> joiner.add(node.getOrDefault(field, UUID.randomUUID().toString())));
            //put classifiers
            String id = String.format("%s.%s", joiner.toString(), direction);
            //put classifiers
            element.put(relType.idFieldName(), id);
            element.put(ElasticIndexProviderMappingFactory.TYPE, relation.getType());
            element.put(DIRECTION, direction);

            //populate fields
            populateMetadataFields(context, node, relation, element);

            populatePropertyFields(context, node, relation, element, direction, sides);

            //partition field in case of none static partitioning index
            Optional<Tuple2<String, String>> partition = Optional.empty();

            //in case of a partition field - set in the document builder
            String field = relation.getProps().getPartitionField();
            if (field != null)
                partition = Optional.of(new Tuple2<>(field, parseValue(accessor.property$(field).getType(), node.get(field), sdf.get()).toString()));

            return new DocumentBuilder(element, id, relation.getType(), Optional.empty(), partition);
        } catch (FuseError.FuseErrorException e) {
            return new DocumentBuilder(e.getError());
        }
    }


    /**
     * Relation metadata populator
     *
     * @param context
     * @param element
     */
    private void populateMetadataFields(DataTransformerContext context, Map<String, String> node, Relation relation, ObjectNode element) {
        node.entrySet()
                .stream()
                .filter(m -> accessor.$relation$(relation.getType()).containsMetadata(m.getKey()))
                .filter(m -> validateValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))
                .forEach(m -> element.put(accessor.property$(m.getKey()).getpType(),
                        documentValue(parseValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))));
    }


    /**
     * Relation PropertyFields populator
     *
     * @param context
     * @param element
     * @param direction
     */
    private void populatePropertyFields(DataTransformerContext context, Map<String, String> node, Relation relation, ObjectNode element, String direction,
                                        SideSources sides) {
        node.entrySet()
                .stream()
                .filter(m -> accessor.$relation$(relation.getType()).containsProperty(m.getKey()))
                .filter(m -> validateValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))
                .forEach(m -> element.put(accessor.property$(m.getKey()).getpType(),
                        documentValue(parseValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))));

        RelationshipType relationshipType = accessor.$relation$(relation.getType());
        EPair pair = matchingPair(relationshipType, node);
        switch (direction) {
            case "out":
                element.put(ENTITY_A, populateSide(ENTITY_A, context, node.get(pair.getSideAIdField()), pair.geteTypeA(), relation, node, sides));
                element.put(ENTITY_B, populateSide(ENTITY_B, context, node.get(pair.getSideBIdField()), pair.geteTypeB(), relation, node, sides));
                break;
            case "in":
                element.put(ENTITY_B, populateSide(ENTITY_A, context, node.get(pair.getSideAIdField()), pair.geteTypeA(), relation, node, sides));
                element.put(ENTITY_A, populateSide(ENTITY_B, context, node.get(pair.getSideBIdField()), pair.geteTypeB(), relation, node, sides));
                break;
        }
    }

    /**
     * Pick the single ontology pair this row belongs to. Several pairs can share a destination type
     * (e.g. Dragon->Kingdom and Horse->Kingdom), so the row's source type must be matched too.
     */
    private EPair matchingPair(RelationshipType relationshipType, Map<String, String> node) {
        String sourceType = node.get(SOURCE_TYPE);
        String destType = node.get(DEST_TYPE);
        return relationshipType.getePairs().stream()
                .filter(pair -> pair.geteTypeB().equalsIgnoreCase(destType))
                .filter(pair -> sourceType == null || pair.geteTypeA().equalsIgnoreCase(sourceType))
                .findFirst()
                .orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("CSV Transformation Error",
                        String.format("Relation %s has no ontology pair %s -> %s", relationshipType.getrType(), sourceType, destType))));
    }


    /**
     * populate edge redundant side - as a json object
     *
     * @param side
     * @param context
     * @param sideId
     * @param relation
     * @return
     */
    private ObjectNode populateSide(String side, DataTransformerContext context, String sideId, String sideType, Relation relation, Map<String, String> node,
                                    SideSources sides) {
        ObjectNode entitySide = mapper.createObjectNode();

        //get type (label) of the side node
        Entity entity = indexProvider.getEntity(sideType)
                .map(com.yangdb.fuse.executor.ontology.schema.EventMappings::loadable).orElseThrow(() -> new FuseError.FuseErrorException(new FuseError("Logical Graph Transformation Error", "No matching node found with label " + sideType)));

        //put classifiers
        entitySide.put(ID, sideId);
        entitySide.put(TYPE, entity.getType());

        List<Redundant> redundant = relation.getRedundant(side);
        redundant.forEach(r -> populateRedundantField(r, node, side, entitySide, sides, entity.getType(), sideId));
        return entitySide;
    }

    /**
     * A redundant field: from the row's {@code entityA.<name>} column when it has one, else from the side entity's
     * stored document (KNOWN_ISSUES Q32: the tutorial CSVs carry ids only, so the declared fields were never written
     * and a filter the planner moved onto them matched nothing). An entity that could not be read fails the row (Q112).
     */
    private void populateRedundantField(Redundant redundant, Map<String, String> node, String sideName, ObjectNode map,
                                        SideSources sides, String sideType, String sideId) {
        String key = String.format("%s.%s", sideName, redundant.getRedundantName());
        if (node.containsKey(key)) {
            map.put(redundant.getRedundantName(), parseValue(redundant.getType(), node.get(key), sdf.get()).toString());
        } else {
            Object value = sides.source(sideType, sideId).get(redundant.getName());
            if (value != null)
                map.set(redundant.getRedundantName(), mapper.valueToTree(value));
        }
    }

    /** the stored documents of side entities, and why the ones that could not be read were not */
    private static class SideSources {
        private final Map<String, Map<String, Object>> found = new HashMap<>();
        private final Map<String, String> failed = new HashMap<>();

        private static String key(String type, String id) {
            return type + "\u0000" + id;
        }

        /** empty for an entity that is not stored (yet) */
        private Map<String, Object> source(String type, String id) {
            String key = key(type, id);
            // an entity type can have several indices: the one that has the entity is enough
            if (!found.containsKey(key) && failed.containsKey(key))
                throw new FuseError.FuseErrorException(new FuseError("CSV Transformation Error",
                        String.format("the stored %s %s could not be read for the fields copied from it: %s", type, id, failed.get(key))));
            return found.getOrDefault(key, Collections.emptyMap());
        }
    }

    /**
     * The stored documents of the side entities whose redundant fields the rows don't carry: one real-time multi-get
     * per 1000 ids, so entities loaded just before are seen without a refresh. Entities not found (not loaded yet, or
     * their index isn't there yet) are left out, and their redundant fields stay empty.
     */
    private SideSources sideSources(RelationshipType relType, List<CSVRecord> records) {
        SideSources out = new SideSources();
        Optional<Relation> relation = indexProvider.getRelation(relType.getrType());
        if (!relation.isPresent() || relation.get().getRedundant() == null || relation.get().getRedundant().isEmpty() || client == null) {
            return out;
        }
        Map<String, Set<String>> wanted = new HashMap<>();      // side type -> ids
        Map<String, Set<String>> fields = new HashMap<>();      // side type -> entity fields to read
        for (CSVRecord record : records) {
            Map<String, String> node = record.toMap();
            EPair pair;
            try {
                pair = matchingPair(relType, node);
            } catch (FuseError.FuseErrorException e) {
                continue;   // reported by translate
            }
            want(relation.get(), node, ENTITY_A, pair.geteTypeA(), node.get(pair.getSideAIdField()), wanted, fields);
            want(relation.get(), node, ENTITY_B, pair.geteTypeB(), node.get(pair.getSideBIdField()), wanted, fields);
        }
        wanted.forEach((type, ids) -> {
            List<String> indices = new ArrayList<>();
            // lower case, as LoadUtils writes them
            schema.getPartitions(type).forEach(partition -> partition.getIndices().forEach(index -> indices.add(index.toLowerCase())));
            if (indices.isEmpty()) {
                return;
            }
            String[] includes = fields.get(type).toArray(new String[0]);
            List<String> all = new ArrayList<>(ids);
            for (int from = 0; from < all.size(); from += 1000) {
                org.opensearch.action.get.MultiGetRequestBuilder get = client.prepareMultiGet();
                for (String id : all.subList(from, Math.min(from + 1000, all.size()))) {
                    for (String index : indices) {
                        get.add(new org.opensearch.action.get.MultiGetRequest.Item(index, id)
                                .fetchSourceContext(new org.opensearch.search.fetch.subphase.FetchSourceContext(true, includes, null)));
                    }
                }
                for (org.opensearch.action.get.MultiGetItemResponse item : get.get().getResponses()) {
                    if (item.isFailed()) {
                        if (!(item.getFailure().getFailure() instanceof IndexNotFoundException))
                            out.failed.put(SideSources.key(type, item.getId()), item.getFailure().getMessage());
                    } else if (item.getResponse().isExists() && item.getResponse().getSourceAsMap() != null) {
                        out.found.put(SideSources.key(type, item.getId()), item.getResponse().getSourceAsMap());
                    }
                }
            }
        });
        return out;
    }

    private void want(Relation relation, Map<String, String> node, String side, String sideType, String sideId,
                      Map<String, Set<String>> wanted, Map<String, Set<String>> fields) {
        if (sideId == null) {
            return;
        }
        Optional<Entity> entity = indexProvider.getEntity(sideType);
        if (!entity.isPresent()) {
            return;
        }
        for (Redundant r : relation.getRedundant(side)) {
            if (!node.containsKey(String.format("%s.%s", side, r.getRedundantName()))) {
                wanted.computeIfAbsent(entity.get().getType(), t -> new HashSet<>()).add(sideId);
                fields.computeIfAbsent(entity.get().getType(), t -> new HashSet<>()).add(r.getName());
            }
        }
    }


    /**
     * Entity metadata populator
     *
     * @param context
     * @param element
     */
    private void populateMetadataFields(DataTransformerContext context, Map<String, String> node, Entity entity, ObjectNode element) {
        node.entrySet()
                .stream()
                .filter(m -> accessor.$entity$(entity.getType()).containsMetadata(m.getKey()))
                .filter(m -> validateValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))
                .forEach(m -> element.put(accessor.property$(m.getKey()).getpType(),
                        documentValue(parseValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))));
    }


    /**
     * Entity PropertyFields populator
     *
     * @param context
     * @param element
     */
    private void populatePropertyFields(DataTransformerContext context, Map<String, String> node, Entity entity, ObjectNode element) {
        node.entrySet()
                .stream()
                .filter(m -> accessor.$entity$(entity.getType()).containsProperty(m.getKey()))
                .filter(m -> validateValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))
                .forEach(m -> element.put(accessor.property$(m.getKey()).getpType(),
                        documentValue(parseValue(accessor.property$(m.getKey()).getType(), m.getValue(), sdf.get()))));
    }


    /**
     * Csv Graph element Container
     */
    public interface CsvElement {
        String label();

        /**
         * todo - calculate the type according to the ontology
         *
         * @return
         */
        String type();

        Reader content();
    }


}
