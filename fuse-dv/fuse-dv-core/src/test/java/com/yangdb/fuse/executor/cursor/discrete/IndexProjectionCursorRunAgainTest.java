package com.yangdb.fuse.executor.cursor.discrete;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.BulkClient;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Matchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * F35.3b: a projection cursor opened again on another engine task writes the same documents under the same row numbers,
 * and no row before the page driver has saved its page. What the page driver does with a page is
 * {@code PageDriverBaseHandoverTest}'s.
 */
public class IndexProjectionCursorRunAgainTest {
    private static final int ROWS = 5;
    private final ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
    /** what happened, in order: a page reported or a bulk sent, with its number of rows */
    private final List<String> events = new ArrayList<>();
    /** the saved documents by their id */
    private final Map<String, Map<String, Object>> saved = new TreeMap<>();
    private Ontology dragons;

    @Before
    public void setUp() throws Exception {
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream("schema/Dragons.json")) {
            dragons = new ObjectMapper().readValue(stream, Ontology.class);
        }
    }

    /** a cursor of {@link #ROWS} persons in pages of two, of a query whose latest cursor is "9" */
    private IndexProjectionCursor cursor(String cursorId, long firstRow, Drain drain) throws Exception {
        BulkClient client = new BulkClient((request, listener) -> {
            events.add("bulk of " + request.requests().size());
            request.requests().forEach(row -> saved.put(row.id(), ((IndexRequest) row).sourceAsMap()));
            listener.onResponse(new BulkResponse(new BulkItemResponse[0], 1));
        });
        IndexProjectionCursor cursor = ProjectionCursors.cursor(false, progress, 1, client.client);
        TraversalCursorContext context = cursor.getContext();
        when(context.getCursorId()).thenReturn(cursorId);
        when(context.getQueryResource().getCurrentCursorId()).thenReturn("9");
        AtomicInteger next = new AtomicInteger();
        when(context.next(anyInt())).thenAnswer(i -> {
            List<Path> page = new ArrayList<>();
            while (page.size() < (Integer) i.getArguments()[0] && next.get() < ROWS) {
                Vertex vertex = Mockito.mock(Vertex.class);
                when(vertex.id()).thenReturn("p" + next.incrementAndGet());
                page.add(ImmutablePath.make().extend(vertex, Collections.singleton("p")));
            }
            return page;
        });
        doAnswer(i -> person(String.valueOf(((Vertex) ((Path) i.getArguments()[0]).objects().get(0)).id())))
                .when(cursor).toAssignment(any(Path.class));
        ProjectionCursors.set(IndexProjectionCursor.class, cursor, "resolver", new PartitionResolver.StaticPartitionResolver("projection_test"));
        ProjectionCursors.set(IndexProjectionCursor.class, cursor, "transformer", new ProjectionTransformer(new Ontology.Accessor(dragons), firstRow));
        cursor.takeDrain(drain);
        return cursor;
    }

    private static Assignment<Entity, ?> person(String id) {
        Assignment.Builder<Entity, ?> builder = Assignment.Builder.instance();
        return builder.withEntity(Entity.Builder.instance().withEID(id).withEType("Person")
                .withETag(Collections.singleton("p"))
                .withProperties(Collections.singletonList(new Property("name", "Person " + id))).build()).build();
    }

    private Drain drain() {
        Drain drain = Mockito.mock(Drain.class);
        doAnswer(i -> events.add("page of " + ((com.yangdb.fuse.model.results.QueryResultBase) i.getArguments()[1]).getSize()))
                .when(drain).read(eq(2), any());
        return drain;
    }

    @Test
    public void testSecondRunWritesTheSameDocumentsUnderTheSameRowNumbers() throws Exception {
        cursor("1-ab", 7, drain()).getNextResults(2);
        Assert.assertEquals(ProjectionProgress.State.done, progress.get("q1").get().getState());
        Map<String, Map<String, Object>> first = new TreeMap<>(saved);
        Assert.assertEquals(ROWS, first.size());
        cursor("1-ab", 7, drain()).getNextResults(2);
        Assert.assertEquals(first, saved);
    }

    /** before F35.3b a row had the id of the query's latest cursor, so two cursors wrote over each other's rows */
    @Test
    public void testRowsHaveTheIdOfTheirOwnCursorNotOfTheQuerysLatest() throws Exception {
        cursor("1-ab", 0, drain()).getNextResults(2);
        cursor("2-cd", ROWS, drain()).getNextResults(2);
        Assert.assertEquals(2 * ROWS, saved.size());
        Assert.assertEquals(ROWS, saved.values().stream().filter(row -> "1-ab".equals(row.get("cursorId"))).count());
        Assert.assertEquals(ROWS, saved.values().stream().filter(row -> "2-cd".equals(row.get("cursorId"))).count());
        Assert.assertEquals(2 * ROWS, saved.values().stream().map(row -> row.get("rowId")).distinct().count());
    }

    @Test
    public void testEveryPageIsReportedBeforeItsRowsAreSentAndTheEmptyOneToo() throws Exception {
        cursor("1-ab", 0, drain()).getNextResults(2);
        Assert.assertEquals(java.util.Arrays.asList("page of 2", "bulk of 2", "page of 2", "bulk of 2", "page of 1", "bulk of 1", "page of 0"), events);
    }

    @Test
    public void testPageThatIsRefusedIsNotWrittenAndEndsTheProjectionAsFailed() throws Exception {
        Drain drain = Mockito.mock(Drain.class);
        RuntimeException refusal = new IllegalStateException("another engine task holds it");
        AtomicInteger pages = new AtomicInteger();
        doAnswer(i -> {
            if (pages.incrementAndGet() == 2) throw refusal;
            return null;
        }).when(drain).read(anyInt(), any());
        try {
            cursor("1-ab", 0, drain).getNextResults(2);
            Assert.fail("a blocking projection tells its caller");
        } catch (IllegalStateException e) {
            Assert.assertSame(refusal, e);
        }
        Mockito.verify(drain).end(refusal);
        Assert.assertEquals(2, saved.size());
        Assert.assertEquals(ProjectionProgress.State.failed, progress.get("q1").get().getState());
        Assert.assertEquals("another engine task holds it", progress.get("q1").get().getError());
    }
}
