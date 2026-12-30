package com.yangdb.fuse.executor.ontology.schema;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.common.hash.HashCode;
import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import com.yangdb.fuse.executor.ontology.DataTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.DataTransformerContext;
import com.yangdb.fuse.executor.ontology.schema.load.DocumentBuilder;
import com.yangdb.fuse.executor.ontology.schema.load.GraphDataLoader;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.projection.ProjectionAssignment;
import com.yangdb.fuse.model.projection.ProjectionEdge;
import com.yangdb.fuse.model.projection.ProjectionNode;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;

import java.util.concurrent.atomic.AtomicLong;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.yangdb.fuse.executor.ontology.DataTransformer.Utils.sdf;
import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.parseValue;
import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_ID;
import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_TYPE;
import static com.yangdb.fuse.model.GlobalConstants.ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.TAG;
import static com.yangdb.fuse.model.GlobalConstants.TYPE;

/**
 * transforms a single assignment (row) into a projection document (containing list of nodes and within each node a list of first hop edges)
 */
public class ProjectionTransformer implements DataTransformer<DataTransformerContext<List<ProjectionAssignment>>, AssignmentsQueryResult<Entity, Relationship>> {
    private static ObjectMapper mapper = new ObjectMapper();
    private final Ontology.Accessor accessor;
    private final AtomicLong nextRow;
    private static HashFunction hashFunction = Hashing.murmur3_128();


    public ProjectionTransformer(Ontology.Accessor accessor) {
        this(accessor, 0);
    }

    /**
     * @param firstRow the rowId of the first row this transformer numbers: rows are numbered consecutively across
     *                 calls to {@link #transform}, so the rows of one query get 0, 1, 2, ... in result order
     */
    public ProjectionTransformer(Ontology.Accessor accessor, long firstRow) {
        this.accessor = accessor;
        this.nextRow = new AtomicLong(firstRow);
    }

    /** the rowId the next transformed row will get */
    public long nextRow() {
        return nextRow.get();
    }

    @Override
    public DataTransformerContext<List<ProjectionAssignment>> transform(AssignmentsQueryResult<Entity, Relationship> data, GraphDataLoader.Directive directive) {
        DataTransformerContext<List<ProjectionAssignment>> context = new DataTransformerContext<>(mapper);
        context.withContainer(data.getAssignments().stream().map(a -> buildAssignment(data.getQueryId(), data.getCursorId(), data.getTimestamp(), a)).collect(Collectors.toList()));
        translate(context);
        return context;
    }

    private void translate(DataTransformerContext<List<ProjectionAssignment>> context) {
        List<ProjectionAssignment> container = context.getContainer();
        //translate assignments to root level entities - all relations are embedded inside the entities as nested document
        context.withEntities(container.stream().map(this::translate).collect(Collectors.toList()));
    }

    private DocumentBuilder translate(ProjectionAssignment row) {
        ObjectNode rootEntity = mapper.createObjectNode();
        //root level metadata
        rootEntity.put(TYPE, row.getType());
        rootEntity.put(GlobalConstants.ProjectionConfigs.QUERY_ID, row.getQueryId());
        rootEntity.put(GlobalConstants.ProjectionConfigs.CURSOR_ID, row.getCursorId());
        rootEntity.put(GlobalConstants.ProjectionConfigs.EXECUTION_TIME, row.getTimestamp());
        if (row.getRowId() != null) {
            rootEntity.put(GlobalConstants.ProjectionConfigs.ROW_ID, row.getRowId());
        }
        row.getNodes().forEach(node -> translate(rootEntity, node));

        return new DocumentBuilder(rootEntity, String.valueOf(row.getId()), row.getType(), Optional.empty());
    }

    private void translate(ObjectNode root, ProjectionNode node) {
        if (root.get(node.label()) == null) {
            //create the specific node array for the internal nested document
            root.put(node.label(), mapper.createArrayNode());
        }
        com.fasterxml.jackson.databind.node.ArrayNode arrayNode = (ArrayNode) root.get(node.label());

        ObjectNode element = mapper.createObjectNode();
        //node level metadata
        element.put(ID, node.getId());
        element.put(TYPE, node.getLabel());
        element.put(TAG, node.tag());
        //node properties
        node.getProperties().getProperties().forEach((key, value) -> populateField(key, value, element));
        //node inner edges which are nested documents
        node.getProjectionEdge().forEach(edge -> translate(element, edge));
        arrayNode.add(element);
    }

    private void translate(ObjectNode rootNode, ProjectionEdge edge) {
        if (rootNode.get(edge.label()) == null) {
            //create the specific node array for the internal nested document
            rootNode.put(edge.label(), mapper.createArrayNode());
        }
        com.fasterxml.jackson.databind.node.ArrayNode arrayEdge = (ArrayNode) rootNode.get(edge.label());

        ObjectNode element = mapper.createObjectNode();
        //edge level metadata
        element.put(ID, edge.getId());
        element.put(TYPE, edge.getLabel());
        element.put(TAG, edge.tag());
        element.put(DEST_TYPE, edge.getTargetLabel());
        element.put(DEST_ID, edge.getTargetId());
        //edge properties
        edge.getProperties().getProperties().forEach((key, value) -> populateField(key, value, element));
        arrayEdge.add(element);
    }

    private void populateField(String key, Object value, ObjectNode element) {
        String pType = accessor.property$(key).getpType();
        String type = accessor.property$(key).getType();
        if ("geo".equals(type) || "geoValue".equals(type)) {
            // a geo_point field: "lat,lon" (an index's location is often an object, {lat, lon})
            element.put(pType, geoPoint(value));
            return;
        }
        Object result = parseValue(type, value, sdf.get());
        //all primitive non string types
        element.put(pType, result.toString());
    }

    /** a location as a geo_point accepts it, "lat,lon": from an object with lat and lon, or a "lat,lon" string */
    static String geoPoint(Object value) {
        if (value instanceof java.util.Map) {
            java.util.Map<?, ?> map = (java.util.Map<?, ?>) value;
            if (map.get("lat") != null && map.get("lon") != null) {
                return map.get("lat") + "," + map.get("lon");
            }
        }
        if (value instanceof org.geojson.Point) {
            org.geojson.LngLatAlt c = ((org.geojson.Point) value).getCoordinates();
            return c.getLatitude() + "," + c.getLongitude();
        }
        return value.toString().replace(" ", "");
    }

    private ProjectionAssignment buildAssignment(String queryId, String cursorId, long timestamp, Assignment<Entity, Relationship> assignment) {
        HashCode hashCode = hashFunction.hashBytes((queryId + cursorId + assignment.toString()).getBytes());
        ProjectionAssignment projection = new ProjectionAssignment(hashCode.asLong(), queryId, cursorId, timestamp)
                .withRowId(nextRow.getAndIncrement());
        projection.withAll(assignment.getEntities().stream().map(a -> translate(a, assignment)).collect(Collectors.toList()));
        return projection;
    }

    private ProjectionNode translate(Entity entity, Assignment<Entity, Relationship> assignment) {
        ProjectionNode node = new ProjectionNode(entity.id(), entity.geteType());
        node.withTag(entity.tag());
        node.withProperties(entity.getProperties());

        assignment.getRelationships().stream()
                .filter(rel -> isEnd(entity, rel.geteID1(), rel.geteTag1()))
                .forEach(rel -> node.withEdge(translate(rel, assignment)));
        return node;
    }

    private ProjectionEdge translate(Relationship relationship, Assignment<Entity, Relationship> assignment) {
        String targetLabel = assignment.getEntities().stream()
                .filter(entity -> isEnd(entity, relationship.geteID2(), relationship.geteTag2()))
                .findFirst().get().label();
        return new ProjectionEdge(relationship.id(), relationship.tag(), relationship.label(),
                targetLabel, relationship.geteID2(), relationship.isDirectional());
    }

    /**
     * A relationship names its ends by id and tag, not by type. Entities of different types may share an id (a Person 0
     * owning a Dragon 0), so the id alone does not tell them apart (Q109).
     */
    private static boolean isEnd(Entity entity, String id, String tag) {
        return entity.geteID().equals(id) && entity.geteTag().contains(tag);
    }
}
