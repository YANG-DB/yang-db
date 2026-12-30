package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.results.*;
import com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.when;

public class HierarchyFlattenCursorTest {
    /** Vip is a Filter entity over Person */
    private static final GraphElementSchemaProvider SCHEMAS = new GraphElementSchemaProvider.Impl(
            Collections.singletonList(new FilterVertexSchema("Vip", "Person", null, null, Optional.empty(), Optional.empty(),
                    Collections.emptyList(), Optional.empty())),
            Collections.emptyList());

    @Test
    public void testSingleElement(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build()).build();

        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, AssignmentsQueryResult.Builder.instance().build());
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        CsvQueryResult nextResults = (CsvQueryResult) cursor.getNextResults(1000);
        Assert.assertEquals(1, nextResults.getCsvLines().length);
        Assert.assertEquals("\"123\",\"123\",\"0\"", nextResults.getCsvLines()[0]);
    }

    @Test
    public void testOnlyRootsElement(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build()).build();
        AssignmentsQueryResult res2 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build()).build();

        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, res2, AssignmentsQueryResult.Builder.instance().build());
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        CsvQueryResult nextResults = (CsvQueryResult) cursor.getNextResults(1000);
        Assert.assertEquals(2, nextResults.getCsvLines().length);
        List<String> lines = Arrays.asList(nextResults.getCsvLines());
        Assert.assertTrue(lines.contains("\"123\",\"123\",\"0\""));
        Assert.assertTrue(lines.contains("\"124\",\"124\",\"0\""));
    }

    @Test
    public void testSinglePath(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                                .withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build()).build();


        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, AssignmentsQueryResult.Builder.instance().build());
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        CsvQueryResult nextResults = (CsvQueryResult) cursor.getNextResults(1000);
        Assert.assertEquals(4, nextResults.getCsvLines().length);
        List<String> lines = Arrays.asList(nextResults.getCsvLines());
        Assert.assertTrue(lines.contains("\"124\",\"123\",\"1\""));
        Assert.assertTrue(lines.contains("\"123\",\"124\",\"-1\""));
        Assert.assertTrue(lines.contains("\"124\",\"124\",\"0\""));
        Assert.assertTrue(lines.contains("\"123\",\"123\",\"0\""));

    }

    @Test(expected = IllegalArgumentException.class)
    public void testSinglePathAndCycle(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                                .withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("125").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("126").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("126").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("125").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .build();


        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);
        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, AssignmentsQueryResult.Builder.instance().build());

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        cursor.getNextResults(1000);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testInternalCycle(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                                .withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("125").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("125").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .build();


        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);
        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, AssignmentsQueryResult.Builder.instance().build());

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        cursor.getNextResults(1000);
    }

    @Test
    public void testTree2Levels(){
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult res1 = AssignmentsQueryResult.Builder.instance().
                withAssignment(
                        Assignment.Builder.instance().
                                withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                                .withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("123").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("125").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .withAssignment(Assignment.Builder.instance().
                        withEntity(Entity.Builder.instance().withEID("126").withETag(Stream.of("Child").toJavaSet()).withEType("Entity").build())
                        .withEntity(Entity.Builder.instance().withEID("124").withETag(Stream.of("Parent").toJavaSet()).withEType("Entity").build()).build())
                .build();


        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);
        when(cursorMock.getNextResults(anyInt())).thenReturn(res1, AssignmentsQueryResult.Builder.instance().build());

        HierarchyFlattenCursor cursor = new HierarchyFlattenCursor(cursorMock, null);
        QueryResultBase nextResults = cursor.getNextResults(1000);
        Assert.assertEquals(14, nextResults.getSize());

    }

    /** the sorted lines of the rows, each a child and, unless it is a root, its parent */
    private static List<String> flatten(Assignment... rows) {
        PathsTraversalCursor cursorMock = Mockito.mock(PathsTraversalCursor.class);
        AssignmentsQueryResult page = AssignmentsQueryResult.Builder.instance().withAssignments(Arrays.asList(rows)).build();
        when(cursorMock.getNextResults(anyInt())).thenReturn(page, AssignmentsQueryResult.Builder.instance().build());
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class);
        when(cursorMock.getContext()).thenReturn(context);
        when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        when(context.getSchemaProvider()).thenReturn(SCHEMAS);

        CsvQueryResult result = (CsvQueryResult) new HierarchyFlattenCursor(cursorMock, null).getNextResults(1000);
        return Stream.of(result.getCsvLines()).sorted().toJavaList();
    }

    private static Entity entity(String type, String id, String tag) {
        return Entity.Builder.instance().withEID(id).withETag(Stream.of(tag).toJavaSet()).withEType(type).build();
    }

    private static Assignment row(Entity... entities) {
        return Assignment.Builder.instance().withEntities(Arrays.asList(entities)).build();
    }

    /** Q109: Person 0 is the parent of Dragon 0: two entities, not a cycle */
    @Test
    public void testParentAndChildOfDifferentTypesSharingAnIdAreNotACycle(){
        Assert.assertEquals(
                Arrays.asList("\"0\",\"0\",\"-1\"", "\"0\",\"0\",\"0\"", "\"0\",\"0\",\"0\"", "\"0\",\"0\",\"1\""),
                flatten(
                        row(entity("Person", "0", "Child")),
                        row(entity("Dragon", "0", "Child"), entity("Person", "0", "Parent"))));
    }

    /** Q109: Person 1 has the child Person 2, Dragon 1 the child Dragon 3 */
    @Test
    public void testEntitiesOfDifferentTypesSharingAnIdDoNotShareTheirChildren(){
        Assert.assertEquals(
                Arrays.asList(
                        "\"1\",\"1\",\"0\"", "\"1\",\"1\",\"0\"", "\"1\",\"2\",\"1\"", "\"1\",\"3\",\"1\"",
                        "\"2\",\"1\",\"-1\"", "\"2\",\"2\",\"0\"", "\"3\",\"1\",\"-1\"", "\"3\",\"3\",\"0\""),
                flatten(
                        row(entity("Person", "1", "Child")),
                        row(entity("Dragon", "1", "Child")),
                        row(entity("Person", "2", "Child"), entity("Person", "1", "Parent")),
                        row(entity("Dragon", "3", "Child"), entity("Dragon", "1", "Parent"))));
    }

    /** a Filter entity is a stored entity of its base type: Vip 1 as a child and Person 1 as a parent are one vertex */
    @Test
    public void testAFilterEntityAndItsBaseAreOneVertex(){
        Assert.assertEquals(
                Arrays.asList("\"1\",\"1\",\"0\"", "\"1\",\"2\",\"1\"", "\"2\",\"1\",\"-1\"", "\"2\",\"2\",\"0\""),
                flatten(
                        row(entity("Vip", "1", "Child")),
                        row(entity("Vip", "2", "Child"), entity("Person", "1", "Parent"))));
    }
}
