package com.yangdb.fuse.executor.ontology.schema.load;

import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.core.action.ActionListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.*;
import static com.yangdb.fuse.executor.ontology.schema.load.ParallelBulksTest.awaitState;
import static com.yangdb.fuse.executor.ontology.schema.load.ParallelBulksTest.inBackground;

/** load.bulk.inFlight (KNOWN_ISSUES Q101): one load with several bulks on their way counts every row exactly once */
public class LoadBulksInFlightTest {
    private static final PartitionResolver RESOLVER = Mockito.mock(PartitionResolver.class);

    static {
        Mockito.when(RESOLVER.getPartition(Mockito.anyString())).thenReturn(new StaticIndexPartitions("idx_dragon"));
        // log4j can't be initialized on an interrupted thread: do it here, not in the tests that interrupt a load
        ChunkedBulkLoader.isRejection(rejection());
    }

    private static LoadSettings settings(int maxRows, int retries, int inFlight) {
        return new LoadSettings(maxRows, Long.MAX_VALUE, retries, 1, false, false, inFlight);
    }

    private static Response load(BulkClient client, LoadSettings settings, int rows) {
        return LoadUtils.loadChunked(RESOLVER, client.client, context(rows, 0), IndexRequest.OpType.INDEX, settings);
    }

    private static List<String> errors(Response response) {
        return response.getFailures().stream().map(FuseError::getErrorDescription).collect(Collectors.toList());
    }

    /** a bulk the test answers when it wants to */
    private static final class Held {
        private final BulkRequest request;
        private final ActionListener<BulkResponse> listener;

        private Held(BulkRequest request, ActionListener<BulkResponse> listener) {
            this.request = request;
            this.listener = listener;
        }

        private void store() {
            listener.onResponse(allOk(request));
        }
    }

    private static Held next(BlockingQueue<Held> held) throws InterruptedException {
        Held bulk = held.poll(10, TimeUnit.SECONDS);
        Assert.assertNotNull("no bulk was sent", bulk);
        return bulk;
    }

    /** the second of three bulks fails as a whole, the third has a refused row and one that can't be mapped */
    private static BulkClient failing() {
        return new BulkClient((request, listener) -> {
            List<String> ids = BulkClient.ids(request);
            if (ids.contains("e2")) {
                listener.onFailure(new IllegalArgumentException("node went away"));
            } else if (ids.contains("e4") && ids.contains("e5")) {
                listener.onResponse(new BulkResponse(new BulkItemResponse[]{rejected(0, "e4"),
                        failed(1, "e5", new IllegalArgumentException("mapper [x]"))}, 1));
            } else {
                listener.onResponse(allOk(request));
            }
        });
    }

    @Test
    public void testOneInFlightAnswersExactlyAsTheLoaderThatSendsOneBulkAtATime() {
        BulkClient client = failing();
        Response one = load(client, settings(2, 2, 1), 6);
        BulkClient before = failing();
        Response expected = LoadUtils.loadChunked(RESOLVER, IndexRequest.OpType.INDEX,
                new ChunkedBulkLoader(settings(2, 2, 1), request -> before.client.bulk(request).actionGet()),
                new LoadProfile(new LoadProfileTest.FakeOps(), settings(2, 2, 1)), batches -> batches.accept(context(6, 0)));

        Assert.assertEquals(Arrays.asList(Arrays.asList("e0", "e1"), Arrays.asList("e2", "e3"), Arrays.asList("e4", "e5"),
                Collections.singletonList("e4")), client.sent);
        Assert.assertEquals(before.sent, client.sent);
        Assert.assertEquals(Arrays.asList("e0", "e1", "e4"), one.getSuccesses());
        Assert.assertEquals(expected.getSuccesses(), one.getSuccesses());
        Assert.assertEquals(errors(expected), errors(one));
        Mockito.verify(client.client, Mockito.never()).execute(Mockito.any(), Mockito.any(), Mockito.any());
    }

    @Test
    public void testAFailedBulkIsReportedAsWithOneInFlightAndFailsNoOther() {
        BulkClient client = failing();
        Response several = load(client, settings(2, 2, 3), 6);
        Response one = load(failing(), settings(2, 2, 1), 6);
        Assert.assertEquals("only the refused row is sent again", Collections.singletonList("e4"), client.sent.get(3));
        Assert.assertEquals(4, client.sent.size());
        Assert.assertEquals(one.getSuccesses(), several.getSuccesses());
        Assert.assertEquals(errors(one), errors(several));
        Assert.assertTrue(errors(several).toString(), errors(several).get(1).startsWith("bulk 2 of 3 (2 rows) failed: "));
    }

    @Test
    public void testNeverMoreThanTheSettingAreInFlightAndEveryRowIsCountedOnce() throws Exception {
        ExecutorService domain = Executors.newFixedThreadPool(8);
        AtomicInteger now = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        AtomicInteger bulks = new AtomicInteger();
        BulkClient client = new BulkClient((request, listener) -> {
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            int number = bulks.incrementAndGet();
            domain.execute(() -> {
                try {
                    Thread.sleep(number % 5);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                now.decrementAndGet();
                // every seventh bulk is refused as a whole, and stored when it is sent again
                if (number % 7 == 0)
                    listener.onFailure(rejection());
                else
                    listener.onResponse(allOk(request));
            });
        });
        try {
            Response upload = load(client, settings(10, 20, 4), 2_003);
            Assert.assertTrue(errors(upload).toString(), upload.getFailures().isEmpty());
            Assert.assertEquals(2_003, upload.getSuccesses().size());
            Assert.assertEquals(2_003, new HashSet<>(upload.getSuccesses()).size());
            Assert.assertTrue("in flight: " + most.get(), most.get() > 1 && most.get() <= 4);
        } finally {
            domain.shutdownNow();
        }
    }

    @Test
    public void testTheLoadReadsOnWhileABulkIsInFlightAndStopsReadingAtTheSetting() throws Exception {
        BlockingQueue<Held> held = new LinkedBlockingQueue<>();
        BulkClient client = new BulkClient((request, listener) -> held.add(new Held(request, listener)));
        Response[] upload = new Response[1];
        Thread loading = inBackground(() -> upload[0] = load(client, settings(1, 0, 3), 5));
        Held first = next(held);
        Held second = next(held);
        Held third = next(held);
        Assert.assertNull("a fourth bulk before any answer", held.poll(100, TimeUnit.MILLISECONDS));

        third.store();
        next(held).store();
        next(held).store();
        second.store();
        first.store();
        loading.join(10_000);
        Assert.assertFalse(loading.isAlive());
        Assert.assertEquals("reported in the order they were answered", Arrays.asList("e2", "e3", "e4", "e1", "e0"), upload[0].getSuccesses());
    }

    @Test
    public void testAFailureWhileReadingWaitsForTheBulksInFlightBeforeTheProfileEnds() throws Exception {
        BlockingQueue<Held> held = new LinkedBlockingQueue<>();
        BulkClient client = new BulkClient((request, listener) -> held.add(new Held(request, listener)));
        LoadSettings settings = new LoadSettings(1, Long.MAX_VALUE, 0, 1, true, false, 4);
        LoadProfileTest.FakeOps ops = new LoadProfileTest.FakeOps().index("idx_dragon", "5s", 1);
        Consumer<Consumer<DataTransformerContext<Object>>> source = batches -> {
            batches.accept(context(3, 0));
            throw new IllegalStateException("side lookup failed");
        };
        Response[] upload = new Response[1];
        Thread loading = inBackground(() -> upload[0] = LoadUtils.loadChunked(RESOLVER, IndexRequest.OpType.INDEX,
                new ChunkedBulkLoader(settings, client.client), new LoadProfile(ops, settings), source));
        List<Held> bulks = Arrays.asList(next(held), next(held), next(held));
        bulks.get(0).store();
        bulks.get(1).store();
        loading.join(100);
        Assert.assertTrue("one bulk has no answer yet", loading.isAlive());
        Assert.assertEquals(Collections.singletonList("apply idx_dragon"), new ArrayList<>(ops.calls));

        bulks.get(2).store();
        loading.join(10_000);
        Assert.assertFalse(loading.isAlive());
        Assert.assertEquals(3, upload[0].getSuccesses().size());
        Assert.assertEquals(1, upload[0].getFailures().size());
        Assert.assertTrue(errors(upload[0]).get(0).contains("side lookup failed"));
        Assert.assertEquals("5s", ops.refresh.get("idx_dragon"));
    }

    @Test
    public void testAnInterruptedLoadCountsTheBulksInFlightAndSendsNoOther() throws Exception {
        BlockingQueue<Held> held = new LinkedBlockingQueue<>();
        BulkClient client = new BulkClient((request, listener) -> held.add(new Held(request, listener)));
        Response[] upload = new Response[1];
        boolean[] interrupted = {false};
        Thread loading = inBackground(() -> {
            upload[0] = load(client, settings(2, 5, 2), 7);
            interrupted[0] = Thread.currentThread().isInterrupted();
        });
        Held first = next(held);
        Held second = next(held);
        awaitState(loading, Thread.State.WAITING);
        loading.interrupt();
        first.store();
        second.listener.onFailure(rejection());
        loading.join(10_000);

        Assert.assertFalse(loading.isAlive());
        Assert.assertTrue("the interrupt is kept for the caller", interrupted[0]);
        Assert.assertEquals("no retry and no other bulk", 2, client.sent.size());
        Assert.assertEquals(Arrays.asList("e0", "e1"), upload[0].getSuccesses());
        List<String> errors = errors(upload[0]);
        Assert.assertEquals(3, errors.size());
        Assert.assertTrue(errors.get(0), errors.get(0).startsWith("bulk 2 of 4 (2 rows) failed: "));
        Assert.assertEquals("bulk 3 of 4 (2 rows) failed: not sent, the load was interrupted", errors.get(1));
        Assert.assertEquals("bulk 4 of 4 (1 rows) failed: not sent, the load was interrupted", errors.get(2));
    }

    @Test
    public void testALoadInterruptedWhileARefusedBulkWaitsToBeSentAgainSendsNoOther() throws Exception {
        BlockingQueue<Held> held = new LinkedBlockingQueue<>();
        BulkClient client = new BulkClient((request, listener) -> held.add(new Held(request, listener)));
        Response[] upload = new Response[1];
        LoadSettings longBackoff = new LoadSettings(1, Long.MAX_VALUE, 5, 60_000, false, false, 2);
        Thread loading = inBackground(() -> upload[0] = load(client, longBackoff, 3));
        Held first = next(held);
        Held second = next(held);
        first.listener.onFailure(rejection());
        awaitState(loading, Thread.State.TIMED_WAITING);
        loading.interrupt();
        second.store();
        loading.join(10_000);

        Assert.assertFalse(loading.isAlive());
        Assert.assertEquals("no retry and no other bulk", 2, client.sent.size());
        Assert.assertEquals(Collections.singletonList("e1"), upload[0].getSuccesses());
        Assert.assertEquals(Arrays.asList("bulk 1 of 3 interrupted while waiting to retry",
                "bulk 3 of 3 (1 rows) failed: not sent, the load was interrupted"), errors(upload[0]));
    }

    @Test
    public void testFailedBulksAreReportedInTheOrderOfTheFileWhateverTheOrderTheyFailedIn() throws Exception {
        BlockingQueue<Held> held = new LinkedBlockingQueue<>();
        BulkClient client = new BulkClient((request, listener) -> {
            // on the loading thread, with a free slot: the load sees the interrupt before it waits for any answer
            if (BulkClient.ids(request).contains("e1"))
                Thread.currentThread().interrupt();
            held.add(new Held(request, listener));
        });
        Response[] upload = new Response[1];
        Thread loading = inBackground(() -> upload[0] = load(client, settings(1, 0, 3), 4));
        Held first = next(held);
        Held second = next(held);
        awaitState(loading, Thread.State.WAITING);
        second.listener.onFailure(rejection());
        first.listener.onFailure(rejection());
        loading.join(10_000);

        Assert.assertFalse(loading.isAlive());
        Assert.assertEquals("no other bulk", 2, client.sent.size());
        Assert.assertTrue(upload[0].getSuccesses().isEmpty());
        List<String> errors = errors(upload[0]);
        Assert.assertEquals(errors.toString(), 4, errors.size());
        for (int i = 0; i < 4; i++)
            Assert.assertTrue(errors.toString(), errors.get(i).startsWith("bulk " + (i + 1) + " of 4 (1 rows) failed: "));
    }
}
