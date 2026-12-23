package com.yangdb.fuse.executor.cursor.discrete;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.BulkClient;
import com.yangdb.fuse.executor.ontology.schema.load.DataTransformerContext;
import com.yangdb.fuse.executor.ontology.schema.load.DocumentBuilder;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.DocWriteRequest;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexResponse;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.index.shard.ShardId;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * A projection with several bulk writes in flight: what its progress counts, when it is busy, and how it ends when rows
 * are refused or the reading fails. Each page has one row; its document's id is the number of the page.
 */
public class IndexProjectionCursorBulksTest {
    private final ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
    private final BlockingQueue<ActionListener<BulkResponse>> listeners = new LinkedBlockingQueue<>();
    private final AtomicInteger pagesRead = new AtomicInteger();

    /** reads {@code pages} pages, then an empty one, or fails there with {@code readFailure} */
    private IndexProjectionCursor cursor(boolean async, int bulksInFlight, int pages, RuntimeException readFailure, BulkClient client) throws Exception {
        IndexProjectionCursor cursor = ProjectionCursors.cursor(async, progress, bulksInFlight, client.client);
        when(cursor.getContext().next(anyInt())).thenAnswer(i -> {
            if (pagesRead.get() == pages) {
                if (readFailure != null) throw readFailure;
                return Collections.<Path>emptyList();
            }
            // a new match each page: repeated ones are dropped
            Vertex vertex = Mockito.mock(Vertex.class);
            when(vertex.id()).thenReturn(pagesRead.incrementAndGet());
            return Collections.<Path>singletonList(ImmutablePath.make().extend(vertex, Collections.singleton("h")));
        });
        doReturn(Assignment.Builder.instance().build()).when(cursor).toAssignment(any(Path.class));
        ProjectionTransformer transformer = Mockito.mock(ProjectionTransformer.class);
        when(transformer.transform(any(), any())).thenAnswer(i -> {
            DataTransformerContext<Object> documents = new DataTransformerContext<>(new ObjectMapper());
            documents.withEntities(Collections.singletonList(new DocumentBuilder(
                    new ObjectMapper().createObjectNode(), String.valueOf(pagesRead.get()), "Projection", Optional.empty())));
            return documents;
        });
        ProjectionCursors.set(IndexProjectionCursor.class, cursor, "transformer", transformer);
        ProjectionCursors.set(IndexProjectionCursor.class, cursor, "resolver", new PartitionResolver.StaticPartitionResolver("projection_test"));
        return cursor;
    }

    /** a client whose bulks wait until the test answers them */
    private BulkClient held() {
        return new BulkClient((request, listener) -> listeners.add(listener));
    }

    private ActionListener<BulkResponse> nextBulk() throws InterruptedException {
        ActionListener<BulkResponse> listener = listeners.poll(10, TimeUnit.SECONDS);
        Assert.assertNotNull("no bulk was sent", listener);
        return listener;
    }

    private static BulkResponse stored() {
        return new BulkResponse(new BulkItemResponse[]{new BulkItemResponse(0, DocWriteRequest.OpType.INDEX,
                new IndexResponse(new ShardId("projection_test", "uuid", 0), "1", 1, 1, 1, true))}, 1);
    }

    private static BulkResponse refused(BulkRequest request, String cause, String id) {
        return new BulkResponse(new BulkItemResponse[]{new BulkItemResponse(0, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure("projection_test", id, new IllegalArgumentException(cause + " in document " + id)))}, 1);
    }

    private void awaitTrue(String what, java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(1);
        }
        Assert.assertTrue(what, condition.getAsBoolean());
    }

    @Test
    public void testReadsOnWhileBulksAreInFlightAndIsBusyUntilTheLastIsAnswered() throws Exception {
        IndexProjectionCursor cursor = cursor(true, 4, 2, null, held());
        cursor.getNextResults(1);
        ActionListener<BulkResponse> first = nextBulk();
        ActionListener<BulkResponse> second = nextBulk();
        awaitTrue("both pages are read with no bulk answered", () -> pagesRead.get() == 2);
        Assert.assertEquals("only stored rows count", 0, progress.get("q1").get().getRows());

        second.onResponse(stored());
        awaitTrue("the second bulk counts before the first", () -> progress.get("q1").get().getRows() == 1);
        Assert.assertTrue("the first bulk is still in flight", cursor.isBusy());
        Assert.assertEquals(ProjectionProgress.State.running, progress.get("q1").get().getState());

        first.onResponse(stored());
        ProjectionProgress p = ProjectionCursors.awaitFinished(progress);
        Assert.assertEquals(ProjectionProgress.State.done, p.getState());
        Assert.assertEquals(2, p.getRows());
        Assert.assertEquals(2, p.getPages());
        Assert.assertNull(p.getError());
        Assert.assertTrue("waiting for the last answers is write time", p.getWriteNanos() > 0);
        Assert.assertFalse(cursor.isBusy());
    }

    @Test
    public void testWithACapOfOneTheNextPageIsReadOnlyAfterTheAnswer() throws Exception {
        List<Integer> readWhenAnswered = new ArrayList<>();
        IndexProjectionCursor cursor = cursor(false, 1, 3, null, new BulkClient((request, listener) -> {
            // answered from another thread after a while, as the client does
            new Thread(() -> {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                readWhenAnswered.add(pagesRead.get());
                listener.onResponse(stored());
            }).start();
        }));
        cursor.getNextResults(1);
        Assert.assertEquals(Arrays.asList(1, 2, 3), readWhenAnswered);
        Assert.assertEquals(3, progress.get("q1").get().getRows());
    }

    @Test
    public void testRefusedRowsAreCountedAndEveryDifferentCauseIsInTheProgress() throws Exception {
        IndexProjectionCursor cursor = cursor(false, 4, 5, null, new BulkClient((request, listener) -> {
            int page = Integer.parseInt(request.requests().get(0).id());
            // ids are signed: -3 and 1 are two documents with one cause
            listener.onResponse(page == 5 ? stored() : refused(request, page % 2 == 0 ? "mapper [a]" : "limit of fields", page == 3 ? "-3" : "" + page));
        }));
        cursor.getNextResults(1);

        ProjectionProgress p = progress.get("q1").get();
        Assert.assertEquals("refused rows do not stop a projection", ProjectionProgress.State.done, p.getState());
        Assert.assertEquals(1, p.getRows());
        Assert.assertEquals(4, p.getErrors());
        Assert.assertTrue(p.getError(), p.getError().contains("limit of fields in document 1"));
        Assert.assertTrue(p.getError(), p.getError().contains("mapper [a] in document 2"));
        Assert.assertFalse("the same cause for another document is named once: " + p.getError(), p.getError().contains("document -3"));
    }

    @Test
    public void testAFailedReadStopsWaitsForTheBulksInFlightAndReportsEveryCause() throws Exception {
        BulkClient client = held();
        IndexProjectionCursor cursor = cursor(true, 4, 2, new RuntimeException("all shards failed", new IllegalStateException("scroll gone")), client);
        cursor.getNextResults(1);
        ActionListener<BulkResponse> first = nextBulk();
        ActionListener<BulkResponse> second = nextBulk();
        second.onFailure(new java.net.ConnectException("connection refused"));
        awaitTrue("the refused bulk is counted", () -> progress.get("q1").get().getErrors() == 1);
        Assert.assertTrue(cursor.isBusy());
        Assert.assertEquals("not failed while a bulk is in flight", ProjectionProgress.State.running, progress.get("q1").get().getState());

        first.onResponse(stored());
        ProjectionProgress p = ProjectionCursors.awaitFinished(progress);
        Assert.assertEquals(ProjectionProgress.State.failed, p.getState());
        Assert.assertEquals("a row stored before the end counts", 1, p.getRows());
        for (String cause : Arrays.asList("all shards failed", "scroll gone", "connection refused")) {
            Assert.assertTrue(cause + " in " + p.getError(), p.getError().contains(cause));
        }
        Assert.assertEquals("nothing is sent after the failure", 2, client.sent.size());
        Assert.assertFalse(cursor.isBusy());
    }
}
