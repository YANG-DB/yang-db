package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.yangdb.fuse.executor.cursor.ReturnProjection;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import javaslang.Tuple3;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.apache.tinkerpop.gremlin.structure.VertexProperty;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 7.11b: rows contain only what a selective {@code RETURN} lists; with no spec nothing changes.
 * Pattern: {@code (p:Person)-[o:Own]->(d:Dragon)}.
 */
public class ReturnProjectionCursorTest {
    private Ontology.Accessor ont;
    private Path path;

    @Before
    public void setUp() {
        ont = Mockito.mock(Ontology.Accessor.class);
        for (String n : Arrays.asList("name", "age", "color", "since")) {
            Mockito.when(ont.property(n)).thenReturn(Optional.of(new com.yangdb.fuse.model.ontology.Property(n, n, "string")));
        }
        Vertex p = vertex("p1", "Person", "name", "Ann", "age", 30);
        Vertex d = vertex("d1", "Dragon", "name", "Drogon", "color", "black");
        Edge o = Mockito.mock(Edge.class);
        Mockito.when(o.id()).thenReturn("o1");
        Mockito.when(o.label()).thenReturn("Own");
        Mockito.when(o.outVertex()).thenReturn(p);
        Mockito.when(o.inVertex()).thenReturn(d);
        Mockito.when(o.properties()).thenAnswer(i -> props("since", 2020).iterator());
        path = ImmutablePath.make()
                .extend(p, Collections.singleton("p"))
                .extend(o, Collections.singleton("p-->d"))
                .extend(d, Collections.singleton("d"));
    }

    private static List<VertexProperty> props(Object... kv) {
        List<VertexProperty> props = new ArrayList<>();
        for (int i = 0; i < kv.length; i += 2) {
            VertexProperty vp = Mockito.mock(VertexProperty.class);
            Mockito.when(vp.key()).thenReturn((String) kv[i]);
            Mockito.when(vp.value()).thenReturn(kv[i + 1]);
            props.add(vp);
        }
        return props;
    }

    private static Vertex vertex(String id, String label, Object... kv) {
        Vertex v = Mockito.mock(Vertex.class);
        Mockito.when(v.id()).thenReturn(id);
        Mockito.when(v.label()).thenReturn(label);
        Mockito.when(v.properties()).thenAnswer(i -> props(kv).iterator());
        return v;
    }

    private PathsTraversalCursor cursor(Map<String, List<String>> spec, boolean stubs) {
        PathsTraversalCursor cursor = Mockito.mock(PathsTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        ETyped ep = new ETyped(1, "p", "Person", 2);
        ETyped ed = new ETyped(3, "d", "Dragon", 0);
        Rel rel = new Rel(2, "Own", Rel.Direction.R, null, 3);
        rel.seteTag("o");
        Map<String, EEntityBase> entities = new HashMap<>();
        entities.put("p", ep);
        entities.put("d", ed);
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put("p-->d", new Tuple3<>(ep, rel, ed));
        cursor.eEntityBases = entities;
        cursor.eRels = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;
        cursor.ont = ont;
        cursor.typeProperty = new com.yangdb.fuse.model.ontology.Property("type", "type", "string");
        cursor.returnProjection = new ReturnProjection(spec, ont);
        if (stubs) cursor.withRelationshipEndStubs();
        return cursor;
    }

    private static Map<String, List<String>> spec(Object... tagProps) {
        Map<String, List<String>> spec = new LinkedHashMap<>();
        for (int i = 0; i < tagProps.length; i += 2) {
            spec.put((String) tagProps[i], Arrays.stream(((String) tagProps[i + 1]).split(","))
                    .filter(s -> !s.isEmpty()).collect(Collectors.toCollection(ArrayList::new)));
        }
        return spec;
    }

    private static Entity byId(Assignment<Entity, Relationship> a, String id) {
        return a.getEntities().stream().filter(e -> e.geteID().equals(id)).findFirst().get();
    }

    private static Set<String> types(Collection<Property> props) {
        return props.stream().map(Property::getpType).collect(Collectors.toSet());
    }

    @Test
    public void testNoSpecReturnsEverything() {
        Assignment<Entity, Relationship> a = cursor(new HashMap<>(), false).toAssignment(path);
        Assert.assertEquals(2, a.getEntities().size());
        Assert.assertEquals(1, a.getRelationships().size());
        Assert.assertEquals(new HashSet<>(Arrays.asList("name", "age")), types(byId(a, "p1").getProperties()));
        Assert.assertEquals(new HashSet<>(Arrays.asList("name", "color")), types(byId(a, "d1").getProperties()));
        Assert.assertEquals(Collections.singleton("since"), types(a.getRelationships().get(0).getProperties()));
    }

    @Test
    public void testPropertyOfOneElementDropsTheOthers() {
        Assignment<Entity, Relationship> a = cursor(spec("d", "name"), false).toAssignment(path);
        Assert.assertEquals(1, a.getEntities().size());
        Assert.assertEquals(0, a.getRelationships().size());
        Entity d = a.getEntities().get(0);
        Assert.assertEquals("d1", d.geteID());
        Assert.assertEquals("Dragon", d.geteType());
        Assert.assertEquals(Collections.singleton("d"), d.geteTag());
        Assert.assertEquals(Collections.singleton("name"), types(d.getProperties()));
    }

    @Test
    public void testWholeVariableAndPropertyMix() {
        Assignment<Entity, Relationship> a = cursor(spec("p", "", "d", "color"), false).toAssignment(path);
        Assert.assertEquals(2, a.getEntities().size());
        Assert.assertEquals(new HashSet<>(Arrays.asList("name", "age")), types(byId(a, "p1").getProperties()));
        Assert.assertEquals(Collections.singleton("color"), types(byId(a, "d1").getProperties()));
        Assert.assertEquals(0, a.getRelationships().size());
    }

    @Test
    public void testReturnedRelationshipKeepsEndIdsAndOnlyListedProperties() {
        Assignment<Entity, Relationship> a = cursor(spec("o", "since"), false).toAssignment(path);
        Assert.assertEquals(0, a.getEntities().size());
        Relationship o = a.getRelationships().get(0);
        Assert.assertEquals("p1", o.geteID1());
        Assert.assertEquals("d1", o.geteID2());
        Assert.assertEquals(Collections.singleton("since"), types(o.getProperties()));
    }

    @Test
    public void testGraphStubsForUnreturnedEndsOfReturnedRelationship() {
        Assignment<Entity, Relationship> a = cursor(spec("o", "", "d", "name"), true).toAssignment(path);
        Assert.assertEquals(2, a.getEntities().size());
        Entity stub = byId(a, "p1");
        Assert.assertEquals("p1", stub.geteID());
        Assert.assertEquals("Person", stub.geteType());
        Assert.assertEquals(Collections.singleton("p"), stub.geteTag());
        Assert.assertTrue(stub.getProperties().isEmpty());
        Assert.assertEquals(Collections.singleton("name"), types(byId(a, "d1").getProperties()));
        Assert.assertEquals(1, a.getRelationships().size());
    }

    @Test
    public void testNoStubsWithoutRelationshipAndWithoutFlag() {
        Assert.assertEquals(1, cursor(spec("d", "name"), true).toAssignment(path).getEntities().size());
        Assert.assertEquals(0, cursor(spec("o", ""), false).toAssignment(path).getEntities().size());
    }

    @Test
    public void testCountCountsReturnedElementsOnly() {
        CountTraversalCursor count = Mockito.mock(CountTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        PathsTraversalCursor base = cursor(spec("d", "name"), false);
        count.eRels = base.eRels;
        count.returnProjection = base.returnProjection;
        List<String> labels = count.returnedElements(path).stream().map(Element::label).collect(Collectors.toList());
        Assert.assertEquals(Collections.singletonList("Dragon"), labels);

        count.returnProjection = new ReturnProjection(new HashMap<>(), ont);
        Assert.assertEquals(3, count.returnedElements(path).size());
    }

    @Test
    public void testReturnProjectionNormalizesAndCombinesTags() {
        ReturnProjection rp = new ReturnProjection(spec("p", "name", "d", ""), ont);
        Assert.assertTrue(rp.isActive());
        Assert.assertTrue(rp.keeps("p", "name"));
        Assert.assertFalse(rp.keeps("p", "age"));
        Assert.assertTrue(rp.keeps("d", "anything"));
        Assert.assertTrue(rp.keeps(Arrays.asList("p", "d"), "age")); // a vertex matched by both tags
        Assert.assertFalse(rp.returned("o"));
        Assert.assertEquals(Arrays.asList("p", "d"), new ArrayList<>(rp.tags()));
        Assert.assertTrue(new ReturnProjection(new HashMap<>(), ont).returned("o"));
    }
    // --- 7.13: one row per distinct match, on every cursor, across pages ---

    private static com.yangdb.fuse.executor.cursor.TraversalCursorContext attach(com.yangdb.fuse.executor.cursor.BaseCursor cursor) {
        com.yangdb.fuse.executor.cursor.TraversalCursorContext context =
                Mockito.mock(com.yangdb.fuse.executor.cursor.TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(context.getQueryResource().getQueryMetadata())
                .thenReturn(new com.yangdb.fuse.model.query.QueryMetadata(null, "q1", "q1", false, 0L, 0L));
        try {
            java.lang.reflect.Field field = com.yangdb.fuse.executor.cursor.BaseCursor.class.getDeclaredField("context");
            field.setAccessible(true);
            field.set(cursor, context);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return context;
    }

    @Test
    public void testPathsCursorReturnsAMatchOnceAcrossPages() {
        PathsTraversalCursor cursor = cursor(new HashMap<>(), false);
        com.yangdb.fuse.executor.cursor.TraversalCursorContext context = attach(cursor);
        // page 1 reads the match twice and fills up from the traversal; page 2 sees it again: nothing new
        Mockito.when(context.next(Mockito.anyInt()))
                .thenReturn(Arrays.asList(path, path), Collections.emptyList(), Collections.singletonList(path), Collections.emptyList());
        Assert.assertEquals(1, cursor.toQuery(2).getAssignments().size());
        Assert.assertEquals(0, cursor.toQuery(2).getAssignments().size());
    }

    @Test
    public void testCountCursorCountsAMatchOnce() {
        CountTraversalCursor count = Mockito.mock(CountTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        PathsTraversalCursor base = cursor(new HashMap<>(), false);
        count.eRels = base.eRels;
        count.returnProjection = base.returnProjection;
        com.yangdb.fuse.executor.cursor.TraversalCursorContext context = attach(count);
        Mockito.when(context.getTraversal().hasNext()).thenReturn(true, true, true, false);
        Mockito.when(context.getTraversal().next(Mockito.anyInt())).thenReturn(Arrays.asList(path, path), Collections.singletonList(path));
        com.yangdb.fuse.model.results.AssignmentCount counts =
                (com.yangdb.fuse.model.results.AssignmentCount) count.toQuery(10).getAssignments().get(0);
        Assert.assertEquals(1L, counts.getLabelsCount().get("Person").get());
        Assert.assertEquals(1L, counts.getLabelsCount().get("Own").get());
    }
}
