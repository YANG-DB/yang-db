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
import com.yangdb.fuse.executor.cursor.DistinctMatches;
import com.yangdb.fuse.executor.cursor.ReturnProjection;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.utils.ConversionUtil;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.results.*;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import javaslang.Tuple2;
import javaslang.Tuple3;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Vertex;

import java.util.*;

import static com.yangdb.fuse.model.results.AssignmentsQueryResult.Builder.instance;

/**
 * Created by roman.margolis on 02/10/2017.
 */
public class PathsTraversalCursor extends BaseCursor {

    public static final String RAW = "raw";

    //region Factory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new PathsTraversalCursor((TraversalCursorContext) context);
        }
        //endregion
    }
    //endregion

    //region Constructors
    public PathsTraversalCursor(TraversalCursorContext context) {
        super(context);
        this.ont = new Ontology.Accessor(context.getOntology());

        this.includeEntities = context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.all) ||
                context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.entities);
        this.includeRelationships = context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.all) ||
                context.getCursorRequest().getInclude().equals(CreateCursorRequest.Include.relationships);

        Plan flatPlan = PlanUtil.flat(context.getQueryResource().getExecutionPlan().getPlan());
        if (this.includeEntities) {
            this.eEntityBases = Stream.ofAll(flatPlan.getOps())
                    .filter(planOp -> planOp instanceof EntityOp)
                    .map(planOp -> (EntityOp) planOp)
                    .toJavaMap(planOp -> new Tuple2<>(planOp.getAsgEbase().geteBase().geteTag(), planOp.getAsgEbase().geteBase()));
        }

        if (this.includeRelationships) {
            this.eRels = Stream.ofAll(flatPlan.getOps())
                    .filter(planOp -> planOp instanceof RelationOp)
                    .toJavaMap(planOp -> relationEnds(flatPlan, (RelationOp) planOp));
        }
        this.ranges = Stream.ofAll(flatPlan.getOps())
                .filter(planOp -> planOp instanceof RelationRangeOp)
                .toJavaMap(planOp -> relationEnds(flatPlan, (RelationOp) planOp));

        this.typeProperty = this.ont.property$("type");
        this.returnProjection = ReturnProjection.of(context.getQueryResource().getAsgQuery(), this.ont);
    }

    /**
     * Graph-shaped cursors (graph, projection) ask for this: a returned relationship whose end is not returned
     * brings that end in as an id-only stub, so the graph has no dangling edge (7.11b).
     */
    public PathsTraversalCursor withRelationshipEndStubs() {
        this.relationshipEndStubs = true;
        return this;
    }
    //endregion

    //region Cursor Implementation
    @Override
    public AssignmentsQueryResult getNextResults(int numResults) {
        return toQuery(numResults);
    }
    //endregion

    //endregion

    //region Private Methods
    protected AssignmentsQueryResult toQuery(int numResults) {
        AssignmentsQueryResult.Builder builder = instance();
        final Query pattern = context.getQueryResource().getQuery();
        builder.withPattern(pattern)
                .withQueryId(context.getQueryResource().getQueryMetadata().getId())
                .withCursorId(context.getCursorId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime());

        //build assignments: one row per distinct match, across pages (7.13)
        List<Path> paths = distinctMatches().next(context::next, numResults);
        paths.forEach(path -> builder.withAssignment(toAssignment(path)));
        return builder.build();
    }

    /** the matches this cursor has returned, to drop repeats of them (7.13); one per cursor, kept across pages */
    protected DistinctMatches distinctMatches() {
        if (distinctMatches == null) {
            distinctMatches = new DistinctMatches();
        }
        return distinctMatches;
    }


    protected Assignment toAssignment(Path path) {
//     Todo should be:  Assignment.Builder<Entity,Relationship> builder = Assignment.Builder.instance();
        Assignment.Builder builder = Assignment.Builder.instance();

        List<Object> pathObjects = path.objects();
        List<Binding> bindings = bindings(path);
        for (int objectIndex = 0; objectIndex < pathObjects.size(); objectIndex++) {
            Object pathObject = pathObjects.get(objectIndex);
            Binding binding = bindings.get(objectIndex);
            if (binding == null) {
                continue; // the node the last level of a variable-length step reached: the end entity, bound next
            }

            if (Vertex.class.isAssignableFrom(pathObject.getClass()) && this.includeEntities) {
                if (projection().returned(binding.tag())) {
                    builder.withEntity(toEntity((Vertex) pathObject, binding.tag()));
                } else if (relationshipEndStubs && endStubTags().contains(binding.tag())) {
                    builder.withEntity(toEntityStub((Vertex) pathObject, binding.tag()));
                }
            } else if (Edge.class.isAssignableFrom(pathObject.getClass()) && this.includeRelationships) {
                Tuple3<EEntityBase, Rel, EEntityBase> relTuple = this.eRels.get(binding.label());
                if (!projection().returned(relTuple._2().geteTag())) {
                    continue; // matched, but not part of RETURN
                }
                boolean level = binding.level() > 0;
                String prevTag = level ? binding.fromTag() : relTuple._1().geteTag();
                String nextTag = level ? binding.toTag() : relTuple._3().geteTag();
                Relationship relationship = toRelationship(
                        (Edge) pathObject,
                        prevTag,
                        relTuple._2(),
                        level ? binding.tag() : relTuple._2().geteTag(),
                        nextTag);
                if (relTuple._2().getDir() == Rel.Direction.RL) {
                    setUndirectedEndTags(relationship, (Edge) pathObject, boundTo(prevTag, pathObjects, bindings),
                            prevTag, nextTag);
                }
                builder.withRelationship(relationship);
            } else {
                throw new UnsupportedOperationException("unexpected object in path");
            }
        }

        return builder.build();
    }

    /**
     * The vertex the path binds to {@code tag}. The end a relationship was reached from is not always the element
     * before it: a plan that goes back to an earlier entity adds nothing to the path (Q109).
     */
    private static Vertex boundTo(String tag, List<Object> pathObjects, List<Binding> bindings) {
        for (int i = 0; i < bindings.size(); i++) {
            if (bindings.get(i) != null && tag.equals(bindings.get(i).tag())) {
                return (Vertex) pathObjects.get(i);
            }
        }
        throw new IllegalStateException("no element of the path is bound to " + tag);
    }

    /**
     * What one element of a path is bound to: the plan's label of its step ({@code label}: an entity tag, or the
     * {@code prev<dir>next} label of a relationship) and the tag the row shows. A variable-length relationship (F2.2)
     * has the same labels at every level, so the level is the position: its i-th relationship is
     * {@code <relTag>_r<i>} ({@code level} i, from {@code fromTag} to {@code toTag}) and the node between level i and
     * i + 1 is {@code <relTag>_n<i>}.
     */
    protected record Binding(String label, String tag, int level, String fromTag, String toTag) {
    }

    /**
     * The binding of each element of {@code path}, in order; {@code null} for the node the last level of a
     * variable-length relationship reached, which is the end entity (the next element, or the same one when it also
     * has the entity's label).
     */
    protected List<Binding> bindings(Path path) {
        List<Set<String>> labels = path.labels();
        Map<String, Integer> levels = new HashMap<>();
        labels.forEach(set -> set.stream().filter(ranges()::containsKey).forEach(hop -> levels.merge(hop, 1, Integer::sum)));

        Map<String, Integer> relationships = new HashMap<>();
        Map<String, Integer> nodes = new HashMap<>();
        List<Binding> bindings = new ArrayList<>(labels.size());
        for (Set<String> set : labels) {
            Optional<String> label = set.stream().filter(l -> rangeOfNode(l) == null).findFirst();
            if (!label.isPresent()) {
                String hop = rangeOfNode(set.iterator().next());
                int level = nodes.merge(hop, 1, Integer::sum);
                bindings.add(level < levels.get(hop)
                        ? new Binding(hop, RelationRangeOp.nodeTag(ranges().get(hop)._2().geteTag(), level), level, null, null)
                        : null);
            } else if (ranges().containsKey(label.get())) {
                Tuple3<EEntityBase, Rel, EEntityBase> range = ranges().get(label.get());
                String relTag = range._2().geteTag();
                int level = relationships.merge(label.get(), 1, Integer::sum);
                bindings.add(new Binding(label.get(), RelationRangeOp.relationshipTag(relTag, level), level,
                        level == 1 ? range._1().geteTag() : RelationRangeOp.nodeTag(relTag, level - 1),
                        level == levels.get(label.get()) ? range._3().geteTag() : RelationRangeOp.nodeTag(relTag, level)));
            } else {
                bindings.add(new Binding(label.get(), label.get(), 0, null, null));
            }
        }
        return bindings;
    }

    /** the hop label of the variable-length relationship whose node label this is, or null */
    private String rangeOfNode(String label) {
        if (!label.endsWith(RelationRangeOp.NODE_LABEL_SUFFIX)) {
            return null;
        }
        String hop = label.substring(0, label.length() - RelationRangeOp.NODE_LABEL_SUFFIX.length());
        return ranges().containsKey(hop) ? hop : null;
    }

    /** the variable-length relationships of the plan by hop label (none in tests that build cursors without it) */
    protected Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> ranges() {
        return ranges == null ? Collections.emptyMap() : ranges;
    }

    /** a relationship's {@code prev<dir>next} label (the GTA's) and its ends */
    private static Tuple2<String, Tuple3<EEntityBase, Rel, EEntityBase>> relationEnds(Plan flatPlan, RelationOp relationOp) {
        Optional<EntityOp> prevEntityOp = PlanUtil.prev(flatPlan, relationOp, EntityOp.class);
        Optional<EntityOp> nextEntityOp = PlanUtil.next(flatPlan, relationOp, EntityOp.class);

        String relationLabel = prevEntityOp.get().getAsgEbase().geteBase().geteTag() +
                ConversionUtil.convertDirectionGraphic(relationOp.getAsgEbase().geteBase().getDir()) +
                nextEntityOp.get().getAsgEbase().geteBase().geteTag();

        return new Tuple2<>(relationLabel,
                new Tuple3<>(prevEntityOp.get().getAsgEbase().geteBase(),
                        relationOp.getAsgEbase().geteBase(),
                        nextEntityOp.get().getAsgEbase().geteBase()));
    }

    protected com.yangdb.fuse.model.logical.Vertex<Entity> toEntity(Vertex vertex, String tag) {
        String eType = vertex.label();
        List<Property> properties = Stream.ofAll(vertex::properties)
                .map(this::toProperty)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(p -> projection().keeps(tag, p.getpType()))
                .toJavaList();

        Entity.Builder builder = Entity.Builder.instance();
        builder.withEID(vertex.id().toString());
        builder.withEType(eType);
        builder.withETag(new HashSet<>(Collections.singletonList(tag)));
        builder.withProperties(properties);
        return builder.build();
    }

    /** an entity with its id, type and tag only: the unreturned end of a returned relationship */
    protected static Entity toEntityStub(Vertex vertex, String tag) {
        Entity.Builder builder = Entity.Builder.instance();
        builder.withEID(vertex.id().toString());
        builder.withEType(vertex.label());
        builder.withETag(new HashSet<>(Collections.singletonList(tag)));
        builder.withProperties(new ArrayList<>());
        return builder.build();
    }

    /** what RETURN lists; no spec when not set (tests build cursors without the constructor) */
    protected ReturnProjection projection() {
        if (returnProjection == null) {
            returnProjection = new ReturnProjection(null, null);
        }
        return returnProjection;
    }

    /** tags of the ends of the returned relationships */
    private Set<String> endStubTags() {
        if (endStubTags == null) {
            endStubTags = eRels == null ? Collections.emptySet() : projection().returnedRelationshipEnds(eRels.values());
        }
        return endStubTags;
    }

    protected Relationship toRelationship(Edge edge, String prevTag, Rel rel, String relTag, String nextTag) {
        Relationship.Builder builder = Relationship.Builder.instance();
        builder.withRID(edge.id().toString());
        builder.withRType(rel.getrType());
        builder.withRTag(relTag);
        builder.withEID1(edge.outVertex().id().toString());
        builder.withEID2(edge.inVertex().id().toString());
        //add properties
        List<Property> properties = Stream.ofAll(edge::properties)
                .map(this::toProperty)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(p -> projection().keeps(rel.geteTag(), p.getpType()))
                .toJavaList();

        builder.withProperties(properties);

        switch (rel.getDir()) {
            case R:
                builder.withETag1(prevTag);
                builder.withETag2(nextTag);
                break;

            case L:
                builder.withETag1(nextTag);
                builder.withETag2(prevTag);
        }

        return builder.build();
    }

    /**
     * An undirected pattern {@code (prev)-[r]-(next)} matches relationships stored either way. eID1/eID2 are the
     * stored out/in vertices, so eTag1/eTag2 name the pattern entity each of them is: {@code prevVertex} is the one
     * bound to {@code prevTag}.
     */
    protected static void setUndirectedEndTags(Relationship relationship, Edge edge, Vertex prevVertex,
                                               String prevTag, String nextTag) {
        Vertex out = edge.outVertex();
        boolean outIsPrev = Objects.equals(out.id(), prevVertex.id()) && Objects.equals(out.label(), prevVertex.label());
        relationship.seteTag1(outIsPrev ? prevTag : nextTag);
        relationship.seteTag2(outIsPrev ? nextTag : prevTag);
    }

    protected Optional<Property> toProperty(org.apache.tinkerpop.gremlin.structure.Property vertexProperty) {
        return Stream.of(vertexProperty.key())
                .map(key -> this.ont.property(key))
                .filter(Optional::isPresent)
                .filter(property -> !property.get().getpType().equals(this.typeProperty.getpType()))
                .map(property -> new Property(property.get().getpType(), RAW, vertexProperty.value()))
                .toJavaOptional();
    }
    //endregion

    //region Fields
    protected Ontology.Accessor ont;
    protected Map<String, EEntityBase> eEntityBases;
    protected Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> eRels;
    /** F2.2: the variable-length relationships by hop label */
    protected Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> ranges;

    protected com.yangdb.fuse.model.ontology.Property typeProperty;

    boolean includeEntities;
    boolean includeRelationships;

    /** what RETURN lists (7.11b); with no spec every method answers "all", so nothing is trimmed */
    protected ReturnProjection returnProjection;
    private boolean relationshipEndStubs;
    private DistinctMatches distinctMatches;
    private Set<String> endStubTags;
    //endregion
}
