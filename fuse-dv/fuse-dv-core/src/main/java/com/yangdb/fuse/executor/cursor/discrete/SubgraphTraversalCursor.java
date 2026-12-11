package com.yangdb.fuse.executor.cursor.discrete;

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

import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.results.SubgraphQueryResult;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * F27: the {@code subgraph} cursor. It reads the query's matches as the {@code paths} cursor does (with the ends of
 * returned relationships, as the {@code graph} cursor does) and returns the distinct nodes and edges among them,
 * each with the hop it was reached at: its pattern distance from the pattern's first node. Each page holds only what
 * no earlier page of the cursor sent, nearest first (by hop, then type, then id).
 */
public class SubgraphTraversalCursor extends BaseCursor {
    public static class Factory implements CursorFactory {
        @Override
        public Cursor createCursor(Context context) {
            TraversalCursorContext traversal = (TraversalCursorContext) context;
            return new SubgraphTraversalCursor(new PathsTraversalCursor(traversal).withRelationshipEndStubs(),
                    hops(traversal.getQueryResource().getAsgQuery()));
        }
    }

    public SubgraphTraversalCursor(Cursor<TraversalCursorContext> cursor, Map<String, Integer> hops) {
        super(cursor.getContext());
        this.cursor = cursor;
        this.hops = hops;
        this.sentNodes = new HashSet<>();
        this.sentEdges = new HashSet<>();
    }

    @Override
    public SubgraphQueryResult getNextResults(int numResults) {
        AssignmentsQueryResult<Entity, Relationship> matches =
                (AssignmentsQueryResult<Entity, Relationship>) this.cursor.getNextResults(numResults);
        SubgraphQueryResult page = new SubgraphQueryResult();
        page.setQueryId(matches.getQueryId());
        page.setCursorId(matches.getCursorId());
        page.setTimestamp(matches.getTimestamp());
        page.setRows(matches.getSize());

        Map<String, SubgraphQueryResult.Node> nodes = new LinkedHashMap<>();
        Map<String, SubgraphQueryResult.Edge> edges = new LinkedHashMap<>();
        for (Assignment<Entity, Relationship> row : matches.getAssignments()) {
            Map<String, Entity> byTag = new HashMap<>();
            for (Entity entity : row.getEntities()) {
                entity.geteTag().forEach(tag -> byTag.put(tag, entity));
                addNode(nodes, entity);
            }
            for (Relationship relationship : row.getRelationships()) {
                addEdge(edges, relationship, byTag);
            }
        }
        // nearest first: by hop, then type, then id
        nodes.values().stream()
                .sorted(Comparator.comparing(SubgraphQueryResult.Node::getHop, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SubgraphQueryResult.Node::getType, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SubgraphQueryResult.Node::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(page.getNodes()::add);
        edges.values().stream()
                .sorted(Comparator.comparing(SubgraphQueryResult.Edge::getHop, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SubgraphQueryResult.Edge::getType, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SubgraphQueryResult.Edge::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(page.getEdges()::add);
        this.sentNodes.addAll(nodes.keySet());
        this.sentEdges.addAll(edges.keySet());
        return page;
    }

    private void addNode(Map<String, SubgraphQueryResult.Node> nodes, Entity entity) {
        String key = entity.geteType() + ":" + entity.geteID();
        if (this.sentNodes.contains(key)) {
            return;
        }
        SubgraphQueryResult.Node node = nodes.computeIfAbsent(key,
                k -> new SubgraphQueryResult.Node(entity.geteID(), entity.geteType(), null));
        for (String tag : entity.geteTag()) {
            node.getTags().add(tag);
            node.setHop(lower(node.getHop(), this.hops.get(tag)));
        }
        putProperties(node.getProperties(), entity.getProperties());
    }

    private void addEdge(Map<String, SubgraphQueryResult.Edge> edges, Relationship relationship, Map<String, Entity> byTag) {
        String key = relationship.getrType() + ":" + relationship.getrID();
        if (this.sentEdges.contains(key) || edges.containsKey(key)) {
            return;
        }
        Integer hop1 = this.hops.get(relationship.geteTag1());
        Integer hop2 = this.hops.get(relationship.geteTag2());
        Integer hop = hop1 == null ? hop2 : hop2 == null ? hop1 : Math.max(hop1, hop2);
        SubgraphQueryResult.Edge edge = new SubgraphQueryResult.Edge(relationship.getrID(), relationship.getrType(),
                hop, relationship.getrTag(),
                end(relationship.geteID1(), byTag.get(relationship.geteTag1())),
                end(relationship.geteID2(), byTag.get(relationship.geteTag2())));
        putProperties(edge.getProperties(), relationship.getProperties());
        edges.put(key, edge);
    }

    /** an edge's end: its id, and the type of the row's entity under the end's tag (when that entity is this end) */
    private static SubgraphQueryResult.End end(String id, Entity tagged) {
        String type = tagged != null && id != null && id.equals(tagged.geteID()) ? tagged.geteType() : null;
        return new SubgraphQueryResult.End(id, type);
    }

    private static void putProperties(Map<String, Object> into, Collection<Property> properties) {
        if (properties != null) {
            properties.forEach(property -> into.putIfAbsent(property.getpType(), property.getValue()));
        }
    }

    private static Integer lower(Integer a, Integer b) {
        return a == null ? b : b == null ? a : Math.min(a, b);
    }

    /**
     * the pattern distance of each entity tag from the pattern's first node: the relationships on the way from the
     * start (a node reached on two branches keeps the shorter)
     */
    public static Map<String, Integer> hops(AsgQuery query) {
        Map<String, Integer> hops = new HashMap<>();
        if (query != null && query.getStart() != null) {
            walk(query.getStart(), -1, hops, new HashSet<>());
        }
        return hops;
    }

    private static void walk(AsgEBase<? extends EBase> element, int hop, Map<String, Integer> hops, Set<AsgEBase<?>> seen) {
        if (!seen.add(element)) {
            return;
        }
        EBase base = element.geteBase();
        int here = hop;
        if (base instanceof Rel) {
            here = hop + 1;
        } else if (base instanceof EEntityBase) {
            here = Math.max(hop, 0);
            String tag = ((EEntityBase) base).geteTag();
            if (tag != null) {
                hops.merge(tag, here, Math::min);
            }
        }
        for (AsgEBase<? extends EBase> next : element.getNext()) {
            walk(next, here, hops, seen);
        }
    }

    private final Cursor<TraversalCursorContext> cursor;
    private final Map<String, Integer> hops;
    private final Set<String> sentNodes;
    private final Set<String> sentEdges;
}
