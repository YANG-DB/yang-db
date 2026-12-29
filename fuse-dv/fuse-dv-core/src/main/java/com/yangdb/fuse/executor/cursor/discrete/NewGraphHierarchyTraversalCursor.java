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
import com.yangdb.fuse.dispatcher.utils.PlanUtil;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.ReturnProjection;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.utils.ConversionUtil;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.results.*;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import javaslang.Tuple2;
import javaslang.Tuple3;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.apache.tinkerpop.gremlin.structure.VertexProperty;

import java.util.*;

public class NewGraphHierarchyTraversalCursor extends BaseCursor {
    //region Factory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new NewGraphHierarchyTraversalCursor((TraversalCursorContext)context,
                    ((CreateGraphHierarchyCursorRequest)context.getCursorRequest()).getCountTags());
        }
        //endregion
    }
    //endregion

    //region Constructors
    public NewGraphHierarchyTraversalCursor(TraversalCursorContext context, Iterable<String> countTags) {
        super(context);
        this.countTags = Stream.ofAll(countTags).toJavaSet();
        this.distinctKeys = new HashSet<>();

        this.context = context;
        this.ont = new Ontology.Accessor(context.getOntology());
        this.typeProperty = this.ont.property$("type");
        this.returnProjection = ReturnProjection.of(context.getQueryResource().getAsgQuery(), this.ont);

        this.includeEntities = context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.all) ||
                context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.entities);
        this.includeRelationships = context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.all) ||
                context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.relationships);

        Plan flatPlan = PlanUtil.flat(context.getQueryResource().getExecutionPlan().getPlan());
        if (this.includeRelationships) {
            this.eRels = Stream.ofAll(flatPlan.getOps())
                    .filter(planOp -> planOp instanceof RelationOp)
                    .toJavaMap(planOp -> {
                        RelationOp relationOp = (RelationOp) planOp;
                        Optional<EntityOp> prevEntityOp =
                                PlanUtil.prev(flatPlan, planOp, EntityOp.class);
                        Optional<EntityOp> nextEntityOp =
                                PlanUtil.next(flatPlan, planOp, EntityOp.class);

                        String relationLabel = prevEntityOp.get().getAsgEbase().geteBase().geteTag() +
                                ConversionUtil.convertDirectionGraphic(relationOp.getAsgEbase().geteBase().getDir()) +
                                nextEntityOp.get().getAsgEbase().geteBase().geteTag();

                        return new Tuple2<>(relationLabel,
                                new Tuple3<>(prevEntityOp.get().getAsgEbase().geteBase(),
                                        relationOp.getAsgEbase().geteBase(),
                                        nextEntityOp.get().getAsgEbase().geteBase()));
                    });
            this.endStubTags = this.returnProjection.returnedRelationshipEnds(this.eRels.values());
        }
    }
    //endregion

    //region Cursor Implementation
    /**
     * a page is one row, read on until it has {@code numResults} counted elements (an element is its type and id: a
     * Person 0 and a Dragon 0 are two, Q105) that no earlier page had. After the first page, one that finds no match
     * has no row
     */
    @Override
    public QueryResultBase getNextResults(int numResults) {
        this.countedInPage = 0;
        // Q106: a plain scan, whose every distinct match is another element: no id is kept, as nothing would bound them
        final BudgetScope budget = BudgetScope.current();
        final boolean plainScan = budget != null && budget.isNodesPerPage();
        boolean matched = false;
        Map<String, Map<Vertex, Set<String>>> keyVertexEtagsMap = new HashMap<>();
        Map<String, Tuple2<Edge, String>> keyEdgeEtagMap = new HashMap<>();
        Map<String, Entity> endStubs = new HashMap<>();
        final Query pattern = getContext().getQueryResource().getQuery();
        final Assignment.Builder builder = Assignment.Builder.instance();

        try {
            while(this.countedInPage < numResults) {
                List<Path> paths = context.next();
                if(paths.isEmpty()) {
                    break;
                }

                Path path = paths.get(0);
                if (!distinctMatches.firstTime(path)) {
                    continue; // a repeat, or a path using one relationship twice: not a match (7.13)
                }
                matched = true;
                List<Object> pathObjects = path.objects();
                List<Set<String>> pathLabels = path.labels();
                for (int objectIndex = 0; objectIndex < path.objects().size(); objectIndex++) {
                    Element element = (Element) pathObjects.get(objectIndex);
                    String pathLabel = pathLabels.get(objectIndex).iterator().next();
                    String key = GraphTraversalCursor.key(element);

                    if (this.countTags.contains(pathLabel) && (plainScan || this.distinctKeys.add(key))) {
                        this.countedInPage++;
                    }

                    if (Vertex.class.isAssignableFrom(element.getClass())) {
                        if (this.includeEntities && returnProjection.returned(pathLabel)) {
                            Map<Vertex, Set<String>> vertexEtagsMap = keyVertexEtagsMap.computeIfAbsent(key, k -> new HashMap<>());
                            vertexEtagsMap.computeIfAbsent((Vertex)element, vertex -> new HashSet<>()).add(pathLabel);
                        } else if (this.endStubTags.contains(pathLabel)) {
                            // from the match: the relationship's own end can have another type, a Filter entity's base (F51.1)
                            endStubs.computeIfAbsent(key, k -> PathsTraversalCursor.toEntityStub((Vertex)element, pathLabel));
                        }
                    } else if (Edge.class.isAssignableFrom(element.getClass()) && this.includeRelationships) {
                        if (!returnProjection.returned(this.eRels.get(pathLabel)._2().geteTag())) {
                            continue;
                        }
                        keyEdgeEtagMap.computeIfAbsent(key, k -> new Tuple2<>((Edge)element, pathLabel));
                    }
                }
            }
        } catch (NoSuchElementException ex) {
            //
        }
        if (!matched && this.pageReturned) {
            return pageOf(pattern).build();
        }
        this.pageReturned = true;

        for(Map<Vertex, Set<String>> vertexEtagsMap : keyVertexEtagsMap.values()) {
            Vertex mergedVertex = mergeVertices(Stream.ofAll(vertexEtagsMap.keySet()).toJavaList());
            Set<String> etags = Stream.ofAll(vertexEtagsMap.values()).flatMap(etags1 -> etags1).toJavaSet();
            builder.withEntity(toEntity(mergedVertex, etags));
        }

        for(Tuple2<Edge, String> edgeEtag : keyEdgeEtagMap.values()) {
            Tuple3<EEntityBase, Rel, EEntityBase> relTuple = this.eRels.get(edgeEtag._2());
            builder.withRelationship(toRelationship(
                    edgeEtag._1(),
                    relTuple._1(),
                    relTuple._2(),
                    relTuple._3()));
        }

        endStubs.keySet().removeAll(keyVertexEtagsMap.keySet());
        endStubs.values().forEach(builder::withEntity);

        return pageOf(pattern).withAssignment(builder.build()).build();
    }

    /** the page has at most one row, whatever it read; reading stops short of the counted elements asked for only when no rows are left */
    @Override
    public boolean isExhausted(int asked, int returned) {
        return this.countedInPage < asked;
    }

    private AssignmentsQueryResult.Builder pageOf(Query pattern) {
        return AssignmentsQueryResult.Builder.instance()
                .withPattern(pattern)
                .withQueryId(context.getQueryResource().getQueryMetadata().getId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime());
    }
    //endregion

    //region Private Methods
    private Entity toEntity(Vertex vertex, Set<String> eTags) {
        String eType = vertex.label();
        List<Property> properties = Stream.ofAll(vertex::properties)
                .map(this::toProperty)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(p -> returnProjection.keeps(eTags, p.getpType()))
                .toJavaList();

        Entity.Builder builder = Entity.Builder.instance();
        builder.withEID(vertex.id().toString());
        builder.withEType(eType);
        builder.withETag(eTags);
        builder.withProperties(properties);
        return builder.build();
    }

    private Relationship toRelationship(Edge edge, EEntityBase prevEntity, Rel rel, EEntityBase nextEntity) {
        Relationship.Builder builder = Relationship.Builder.instance();
        builder.withRID(edge.id().toString());
        builder.withRTag(rel.geteTag());
        builder.withRType(rel.getrType());
        builder.withEID1(edge.outVertex().id().toString());
        builder.withEID2(edge.inVertex().id().toString());

        switch (rel.getDir()) {
            case R:
                builder.withETag1(prevEntity.geteTag());
                builder.withETag2(nextEntity.geteTag());
                break;

            case L:
                builder.withETag1(nextEntity.geteTag());
                builder.withETag2(prevEntity.geteTag());
        }

        return builder.build();
    }

    private Optional<Property> toProperty(VertexProperty vertexProperty) {
        return Stream.of(vertexProperty.key())
                .map(key -> this.ont.property(key))
                .filter(Optional::isPresent)
                .filter(property -> !property.get().getpType().equals(this.typeProperty.getpType()))
                .map(property -> new Property(property.get().getpType(), "raw", vertexProperty.value()))
                .toJavaOptional();
    }

    private Vertex mergeVertices(List<Vertex> vertices) {
        Vertex firstVertex = vertices.get(0);

        if (Stream.ofAll(vertices).map(vertex -> vertex.keys().size()).distinct().size() == 1) {
            return firstVertex;
        }

        Set<String> firstVertexPropertyKeys = firstVertex.keys();

        Stream.ofAll(vertices)
                .drop(1)
                .flatMap(vertex -> vertex::properties)
                .filter(property -> !firstVertexPropertyKeys.contains(property.key()))
                .distinctBy(org.apache.tinkerpop.gremlin.structure.Property::key)
                .forEach(property -> firstVertex.property(property.key(), property.value()));

        return firstVertex;
    }
    //endregion

    //region Fields
    private Set<String> countTags;
    /** the type and id of every counted element, of all pages; empty for a plain scan (Q106) */
    private Set<String> distinctKeys;
    /** the elements the last page counted that no page before it had */
    private int countedInPage;
    private boolean pageReturned;
    private final com.yangdb.fuse.executor.cursor.DistinctMatches distinctMatches = new com.yangdb.fuse.executor.cursor.DistinctMatches();
    private Ontology.Accessor ont;

    private com.yangdb.fuse.model.ontology.Property typeProperty;

    private Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> eRels;
    private Set<String> endStubTags = Collections.emptySet();

    boolean includeEntities;
    boolean includeRelationships;
    private ReturnProjection returnProjection;
    //endregion
}
