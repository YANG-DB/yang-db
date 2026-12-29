package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Test;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.core.action.ActionListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.*;

/** several bulks in flight: the cap, answers out of order, refused bulks sent again, and stopping */
public class ParallelBulksTest {
    private static final LoadSettings RETRY = new LoadSettings(1, 1, 2, 1, false, false);

    private final List<Response> answered = Collections.synchronizedList(new ArrayList<>());

    private ParallelBulks bulks(int cap, BulkClient client) {
        return new ParallelBulks(cap, RETRY, client.client, answered::add);
    }

    private static BulkRequestBuilder bulk(BulkClient client, String... ids) {
        BulkRequestBuilder bulk = client.client.prepareBulk();
        for (String id : ids) {
            bulk.add(new IndexRequest("i").id(id).source("{}", XContentType.JSON));
        }
        return bulk;
    }

    private static BulkResponse answer(BulkItemResponse... items) {
        return new BulkResponse(items, 1);
    }

    /** a client that keeps the listener of each bulk until the test answers it */
    private static BulkClient held(BlockingQueue<ActionListener<BulkResponse>> listeners) {
        return new BulkClient((request, listener) -> listeners.add(listener));
    }

    static Thread inBackground(Runnable run) {
        Thread thread = new Thread(run);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void awaitWaiting(Thread thread) throws InterruptedException {
        awaitState(thread, Thread.State.WAITING);
    }

    static void awaitState(Thread thread, Thread.State state) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (thread.getState() != state && System.nanoTime() < deadline) {
            Thread.sleep(1);
        }
        Assert.assertEquals(state, thread.getState());
    }

    private static ActionListener<BulkResponse> next(BlockingQueue<ActionListener<BulkResponse>> listeners) throws InterruptedException {
        ActionListener<BulkResponse> listener = listeners.poll(10, TimeUnit.SECONDS);
        Assert.assertNotNull("no bulk was sent", listener);
        return listener;
    }

    @Test
    public void testWithACapOfOneEveryBulkIsAnsweredBeforeSendReturns() throws Exception {
        BlockingQueue<ActionListener<BulkResponse>> listeners = new LinkedBlockingQueue<>();
        BulkClient client = held(listeners);
        ParallelBulks bulks = bulks(1, client);
        Response first = new Response("1");
        Thread sender = inBackground(() -> bulks.send(bulk(client, "a"), first));
        ActionListener<BulkResponse> listener = next(listeners);
        awaitWaiting(sender);
        Assert.assertTrue(answered.isEmpty());

        listener.onResponse(answer(ok(0, "a")));
        sender.join(10_000);

        Assert.assertFalse(sender.isAlive());
        Assert.assertEquals(Collections.singletonList(first), answered);
        Assert.assertEquals(Collections.singletonList("a"), first.getSuccesses());
    }

    @Test
    public void testSendWaitsOnceTheCapIsReachedAndGoesOnWithAnyAnswer() throws Exception {
        BlockingQueue<ActionListener<BulkResponse>> listeners = new LinkedBlockingQueue<>();
        BulkClient client = held(listeners);
        ParallelBulks bulks = bulks(3, client);
        Response first = new Response("1");
        Response second = new Response("2");
        Response third = new Response("3");
        // two in flight, the third place is for the bulk the caller builds next
        bulks.send(bulk(client, "a"), first);
        bulks.send(bulk(client, "b"), second);
        ActionListener<BulkResponse> a = next(listeners);
        ActionListener<BulkResponse> b = next(listeners);
        Thread sender = inBackground(() -> bulks.send(bulk(client, "c"), third));
        ActionListener<BulkResponse> c = next(listeners);
        awaitWaiting(sender);

        b.onResponse(answer(ok(0, "b")));
        sender.join(10_000);
        Assert.assertFalse("one answer frees a slot, whichever bulk it is", sender.isAlive());
        Assert.assertEquals(Collections.singletonList(second), answered);

        c.onResponse(answer(ok(0, "c")));
        a.onResponse(answer(ok(0, "a")));
        bulks.finish();
        Assert.assertEquals("in the order they were answered", Arrays.asList(second, third, first), answered);
        Assert.assertEquals(Collections.singletonList("a"), first.getSuccesses());
        Assert.assertEquals(Collections.singletonList("c"), third.getSuccesses());
    }

    @Test
    public void testARefusedRowIsSentAgainUntilItIsStored() {
        int[] calls = {0};
        BulkClient client = new BulkClient((request, listener) -> listener.onResponse(
                calls[0]++ == 0 ? answer(ok(0, "a"), rejected(1, "b"), ok(2, "c")) : allOk(request)));
        ParallelBulks bulks = bulks(4, client);
        Response response = new Response("1");
        bulks.send(bulk(client, "a", "b", "c"), response);
        bulks.finish();
        Assert.assertEquals("only the refused row", Arrays.asList(Arrays.asList("a", "b", "c"), Collections.singletonList("b")), client.sent);
        Assert.assertEquals(Arrays.asList("a", "c", "b"), response.getSuccesses());
        Assert.assertTrue(response.getFailures().isEmpty());
        Assert.assertEquals(1, answered.size());
    }

    @Test
    public void testABulkRefusedAsAWholeIsSentAgainAndKeepsItsCauseWhenTheRetriesEnd() {
        BulkClient client = new BulkClient((request, listener) -> listener.onFailure(rejection()));
        ParallelBulks bulks = bulks(4, client);
        Response response = new Response("1");
        bulks.send(bulk(client, "a", "b"), response);
        bulks.finish();
        Assert.assertEquals("the first and 2 retries", 3, client.sent.size());
        Assert.assertTrue(response.getSuccesses().isEmpty());
        Assert.assertEquals(1, response.getFailures().size());
        String text = response.getFailures().get(0).getErrorDescription();
        Assert.assertTrue(text, text.contains("rejected_execution_exception: coordinating operation"));
    }

    @Test
    public void testAnyOtherFailureIsNotSentAgain() {
        BulkClient client = new BulkClient((request, listener) -> {
            if (BulkClient.ids(request).contains("a")) {
                listener.onResponse(answer(failed(0, "a", new IllegalArgumentException("mapper [x]"))));
            } else {
                listener.onFailure(new java.net.ConnectException("connection refused"));
            }
        });
        ParallelBulks bulks = bulks(4, client);
        Response item = new Response("1");
        Response whole = new Response("2");
        bulks.send(bulk(client, "a"), item);
        bulks.send(bulk(client, "b"), whole);
        bulks.finish();
        Assert.assertEquals(2, client.sent.size());
        Assert.assertTrue(item.getFailures().get(0).getErrorDescription().contains("mapper [x]"));
        Assert.assertTrue(whole.getFailures().get(0).getErrorDescription().contains("connection refused"));
    }

    @Test
    public void testAbandonWaitsForTheBulksInFlightAndSendsNoneAgain() throws Exception {
        BlockingQueue<ActionListener<BulkResponse>> listeners = new LinkedBlockingQueue<>();
        BulkClient client = held(listeners);
        ParallelBulks bulks = bulks(4, client);
        Response stored = new Response("1");
        Response refused = new Response("2");
        bulks.send(bulk(client, "a"), stored);
        bulks.send(bulk(client, "b"), refused);
        boolean[] interrupted = {false};
        Thread stopping = inBackground(() -> {
            Thread.currentThread().interrupt();
            bulks.abandon();
            interrupted[0] = Thread.currentThread().isInterrupted();
        });
        next(listeners).onResponse(answer(ok(0, "a")));
        awaitWaiting(stopping);
        next(listeners).onFailure(rejection());
        stopping.join(10_000);

        Assert.assertFalse(stopping.isAlive());
        Assert.assertTrue("the interrupt is kept for the caller", interrupted[0]);
        Assert.assertEquals("no retry", 2, client.sent.size());
        Assert.assertEquals(Collections.singletonList("a"), stored.getSuccesses());
        Assert.assertEquals(1, refused.getFailures().size());
    }

    @Test
    public void testAnInterruptedSendFailsAndLeavesTheBulksToAbandon() throws Exception {
        BlockingQueue<ActionListener<BulkResponse>> listeners = new LinkedBlockingQueue<>();
        BulkClient client = held(listeners);
        ParallelBulks bulks = bulks(1, client);
        Thread.currentThread().interrupt();
        try {
            bulks.send(bulk(client, "a"), new Response("1"));
            Assert.fail("the wait was interrupted");
        } catch (IllegalStateException e) {
            Assert.assertTrue("the flag is kept, then cleared for the next test", Thread.interrupted());
        }
        next(listeners).onResponse(answer(ok(0, "a")));
        bulks.abandon();
        Assert.assertEquals(1, answered.size());
    }
}
