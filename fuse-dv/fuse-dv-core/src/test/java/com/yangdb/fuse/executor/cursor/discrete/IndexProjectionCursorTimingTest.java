package com.yangdb.fuse.executor.cursor.discrete;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.BulkClient;
import com.yangdb.fuse.executor.ontology.schema.load.DataTransformerContext;
import com.yangdb.fuse.executor.ontology.schema.load.DocumentBuilder;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkResponse;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.yangdb.fuse.executor.cursor.discrete.ProjectionCursors.set;
import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Where a projection's time goes, as its progress record reports it: each phase sleeps here for a different time, so a
 * phase counted under another one's name fails (a sleep never ends early, so these lower bounds are not flaky).
 */
public class IndexProjectionCursorTimingTest {
    private static final long SEARCH_MS = 40, TRAVERSE_MS = 20, TRANSFORM_MS = 30, WRITE_MS = 60;

    /** one page with a row, then the empty page that ends the drain; each page sends one search */
    private static IndexProjectionCursor cursor(ProjectionProgressRegistry progress) throws Exception {
        BulkClient client = new BulkClient((request, listener) -> {
            sleep(WRITE_MS);
            listener.onResponse(new BulkResponse(new BulkItemResponse[0], WRITE_MS));
        });
        IndexProjectionCursor cursor = ProjectionCursors.cursor(false, progress, 1, client.client);
        TraversalCursorContext context = cursor.getContext();
        AtomicInteger pages = new AtomicInteger();
        Vertex vertex = Mockito.mock(Vertex.class);
        when(context.next(anyInt())).thenAnswer(i -> {
            // what ProfilingClient does around a search
            ProfileScope scope = ProfileScope.current();
            ProfileScope.Sent sent = scope.sent("search");
            Thread.sleep(SEARCH_MS);
            scope.received(sent, SEARCH_MS, 1, 1);
            Thread.sleep(TRAVERSE_MS);
            List<Path> none = Collections.emptyList();
            return pages.incrementAndGet() == 1 ? Collections.singletonList(ImmutablePath.make().extend(vertex, Collections.singleton("h"))) : none;
        });
        doReturn(Assignment.Builder.instance().build()).when(cursor).toAssignment(any(Path.class));

        ProjectionTransformer transformer = Mockito.mock(ProjectionTransformer.class);
        when(transformer.transform(any(), any())).thenAnswer(i -> {
            Assert.assertNull("the page's own scope is closed once its rows are read", ProfileScope.current());
            Thread.sleep(TRANSFORM_MS);
            return oneDocument();
        });
        set(IndexProjectionCursor.class, cursor, "resolver", new PartitionResolver.StaticPartitionResolver("projection_test"));
        set(IndexProjectionCursor.class, cursor, "transformer", transformer);
        return cursor;
    }

    private static DataTransformerContext<Object> oneDocument() {
        DataTransformerContext<Object> documents = new DataTransformerContext<>(new ObjectMapper());
        documents.withEntities(Collections.singletonList(
                new DocumentBuilder(new ObjectMapper().createObjectNode(), "1", "Projection", Optional.empty())));
        return documents;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertAtLeastMs(String phase, long expectedMs, long nanos) {
        // the sleeps are timed by another clock than nanoTime: a millisecond of slack
        Assert.assertTrue(phase + " " + nanos, nanos >= TimeUnit.MILLISECONDS.toNanos(expectedMs - 1));
    }

    @Test
    public void testProgressSplitsTheDrainIntoReadEngineAndWrite() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        long start = System.nanoTime();
        cursor(progress).getNextResults(10);
        long wall = System.nanoTime() - start;

        ProjectionProgress p = progress.get("q1").get();
        Assert.assertEquals(ProjectionProgress.State.done, p.getState());
        assertAtLeastMs("read: both pages' searches", 2 * SEARCH_MS, p.getReadNanos());
        assertAtLeastMs("engine: both pages' traversal and the transform", 2 * TRAVERSE_MS + TRANSFORM_MS, p.getEngineNanos());
        assertAtLeastMs("write: the one bulk", WRITE_MS, p.getWriteNanos());
        long sum = p.getReadNanos() + p.getEngineNanos() + p.getWriteNanos();
        Assert.assertTrue("no time is counted twice: " + sum + " of " + wall, sum <= wall);
        Assert.assertNull(ProfileScope.current());
    }

    @Test
    public void testProfiledCallKeepsItsScopeAndOnlyTheDrainsOwnSearchesAreCounted() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(progress);
        ProjectionTransformer transformer = Mockito.mock(ProjectionTransformer.class);
        Mockito.doReturn(oneDocument()).when(transformer).transform(any(), any());
        set(IndexProjectionCursor.class, cursor, "transformer", transformer);
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        try {
            ProfileScope.Sent before = scope.sent("search");
            Thread.sleep(SEARCH_MS);
            scope.received(before, SEARCH_MS, 1, 1);
            long earlier = scope.requestNanos();

            cursor.getNextResults(10);

            Assert.assertSame("the call's profile is still open", scope, ProfileScope.current());
            Assert.assertEquals(scope.requestNanos() - earlier, progress.get("q1").get().getReadNanos());
        } finally {
            scope.close();
        }
    }
}
