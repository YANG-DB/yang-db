package com.yangdb.fuse.executor.cursor.discrete;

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

import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.properties.CalculatedEProp;
import com.yangdb.fuse.model.query.properties.projection.CalculatedFieldProjection;
import com.yangdb.fuse.model.results.*;
import javaslang.Tuple2;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.structure.Element;

import java.util.*;

import static com.yangdb.fuse.executor.cursor.discrete.CalculatedFieldsUtil.findCalculaedFields;

/**
 * Created by roman.margolis on 02/10/2017.
 */
public class GraphTraversalCursor extends BaseCursor {
    //region Factory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new GraphTraversalCursor(new PathsTraversalCursor((TraversalCursorContext) context).withRelationshipEndStubs());
        }
        //endregion
    }
    //endregion

    //region Constructors
    public GraphTraversalCursor(Cursor<TraversalCursorContext> cursor) {
        super(cursor.getContext());
        this.cursor = cursor;

        this.fullGraph = new AssignmentsQueryResult<>();
        this.fullGraph.setAssignments(new ArrayList<>());
        this.fullGraph.getAssignments().add(new Assignment());
        this.fullGraph.getAssignments().get(0).setEntities(new ArrayList<>());
        this.fullGraph.getAssignments().get(0).setRelationships(new ArrayList<>());

        this.entityIds = new HashSet<>();
        this.entityTags = new HashSet<>();
        this.relationshipIds = new HashSet<>();
        this.relationshipTags = new HashSet<>();
    }
    //endregion

    //region Cursor Implementation
    /**
     * a page is one row, the graph so far. After the first page, the first one that reads no row repeats the graph, for
     * clients that read until it stops growing; the next has no row, as a paths cursor's page after its last rows (Q104)
     */
    @Override
    public AssignmentsQueryResult getNextResults(int numResults) {
        final Query pattern = getContext().getQueryResource().getQuery();
        this.fullGraph.setPattern(pattern);

        AssignmentsQueryResult newResult = (AssignmentsQueryResult) this.cursor.getNextResults(numResults);
        this.rowsRead = newResult.getSize();
        if (this.rowsRead == 0 && this.pageReturned) {
            if (this.graphRepeated) {
                return newResult;
            }
            this.graphRepeated = true;
        }
        this.pageReturned = true;
        consolidateFullGraph(newResult);

        return this.fullGraph;
    }

    /** the page has at most one row, the graph so far: the rows read for it tell the end */
    @Override
    public boolean isExhausted(int asked, int returned) {
        return this.rowsRead < asked;
    }
    //endregion

    //region Protected Methods
    private void consolidateFullGraph(AssignmentsQueryResult<Entity, Relationship> result) {
        AsgQuery pattern = this.cursor.getContext().getQueryResource().getAsgQuery();

        //get unique entity tags
        Set<String> eTags = Stream.ofAll(result.getAssignments())
                .flatMap(Assignment::getEntities)
                .filter(entity -> !this.entityTags.contains(entity.geteTag()))
                .flatMap(e -> e.geteTag())
                .distinct()
                .toJavaSet();

        //add calculated fields of existing eTags
        Map<String, List<CalculatedEProp>> calculatedFieldsMap = Stream.ofAll(eTags)
                .toJavaMap(p -> new Tuple2<>(p, findCalculaedFields(pattern, p)));

        Map<String, Stream<Entity>> newEntityStreams =
                Stream.ofAll(result.getAssignments())
                        .flatMap(Assignment::getEntities)
                        .filter(entity -> !this.entityIds.contains(key(entity)))
                        .groupBy(GraphTraversalCursor::key).toJavaMap();


        Map<String, Entity> newEntities = Stream.ofAll(newEntityStreams.values())
                .map(entityStream -> {
                    Entity.Builder entityBuilder = Entity.Builder.instance();
                    Stream.ofAll(entityStream).forEach(entityBuilder::withEntity);
                    return entityBuilder.build();
                })
                .toJavaMap(entity -> new Tuple2<>(key(entity), entity));

        Map<String, Relationship> newRelationships =
                Stream.ofAll(result.getAssignments())
                        .flatMap(Assignment::getRelationships)
                        .filter(relationship -> !this.relationshipIds.contains(key(relationship)))
                        .distinctBy(GraphTraversalCursor::key)
                        .toJavaMap(relationship -> new Tuple2<>(key(relationship), relationship));

        //count relations for specific pair of tags
        addCalculatedFields(calculatedFieldsMap, newEntities, newRelationships);

        this.fullGraph.getAssignments().get(0).getEntities().addAll(newEntities.values());
        this.fullGraph.getAssignments().get(0).getRelationships().addAll(newRelationships.values());

        this.fullGraph.getAssignments().get(0).setEntities(
                Stream.ofAll(this.fullGraph.getAssignments().get(0).getEntities())
                        .sortBy(Entity::geteType)
                        .toJavaList());

        this.entityIds.addAll(newEntities.keySet());
        this.relationshipIds.addAll(newRelationships.keySet());
    }

    private void addCalculatedFields(Map<String, List<CalculatedEProp>> calculatedFieldsMap, Map<String, Entity> newEntities, Map<String, Relationship> newRelationships) {
        //for each eTag name -> go over all its calculated fields definitions and...
        for (String entry : calculatedFieldsMap.keySet()) {
            //extract for each entityId a calculated number related to the specific calculated field
            calculatedFieldsMap.get(entry).forEach(field -> {
                Map<String, Integer> calculatedFieldsById = calculateFieldAgg(entry, field, newRelationships);
                calculatedFieldsById.entrySet().forEach(val -> newEntities.values().stream()
                        //the entity with that id under the eTag (newEntities is keyed by type and id)
                        .filter(entity -> entity.geteID().equals(val.getKey()) && entity.geteTag().contains(entry))
                        //for each uniqueId in the relations -> add the calculated field with the calculated value
                        .forEach(entity -> entity
                                .setProperty(new Property(field.getProj().getExpression() +"["+ field.getpType()+"]", val.getValue()))));
            });
        }
    }

    private Map<String, Integer> calculateFieldAgg(String eTag, CalculatedEProp prop, Map<String, Relationship> newRelationships) {
        return Stream.ofAll(newRelationships.values())
                .filter(v -> v.geteTag1().equals(eTag))
                .filter(v -> v.geteTag2().equals(prop.getpType()))
                .groupBy(Relationship::geteID1)
                .toJavaMap(p -> new Tuple2<>(p._1, agg(p._2.toJavaList(), prop.getProj())));
    }

    private int agg(List<Relationship> relationships, CalculatedFieldProjection con) {
        switch (con.getExpression()) {
            case count:
                return relationships.size();
            case max:
                //todo what ?!?!?
                return relationships.size();
            case min:
                //todo what ?!?!?
                return relationships.size();
            case avg:
                //todo what ?!?!?
                return relationships.size();
            case distinct:
                //todo what ?!?!?
                return relationships.size();
            case sum:
                //todo what ?!?!?
                return relationships.size();
            default:
                return relationships.size();
        }
    }

    /**
     * An element is identified by its type and id: two types can use the same id (a Person 0 and a Dragon 0) (Q36).
     */
    static String key(Entity entity) {
        return entity.geteType() + ":" + entity.geteID();
    }

    static String key(Relationship relationship) {
        return relationship.getrType() + ":" + relationship.getrID();
    }

    static String key(Element element) {
        return element.label() + ":" + element.id();
    }

//endregion

    //region Fields
    private Cursor<TraversalCursorContext> cursor;
    private AssignmentsQueryResult<Entity, Relationship> fullGraph;
    private int rowsRead;
    private boolean pageReturned;
    private boolean graphRepeated;

    private Set<String> entityIds;
    private Set<String> entityTags;
    private Set<String> relationshipIds;
    private Set<String> relationshipTags;
    //endregion
}
