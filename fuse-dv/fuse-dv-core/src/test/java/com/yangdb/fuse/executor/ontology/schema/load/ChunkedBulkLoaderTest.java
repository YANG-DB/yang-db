package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Test;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.common.xcontent.XContentType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.*;

/** F10a / KNOWN_ISSUES L5: chunking, retry and per-chunk failures, against a fake transport */
public class ChunkedBulkLoaderTest {

    private static List<IndexRequest> requests(int n, int sourceBytes) {
        List<IndexRequest> requests = new ArrayList<>();
        char[] padding = new char[Math.max(0, sourceBytes - 8)];
        Arrays.fill(padding, 'x');
        for (int i = 0; i < n; i++)
            requests.add(new IndexRequest("idx").id("id" + i).source("{\"a\":\"" + new String(padding) + "\"}", XContentType.JSON));
        return requests;
    }

    private static LoadSettings settings(int rows, long bytes, int retries) {
        return new LoadSettings(rows, bytes, retries, 10, true, false);
    }

    /** records the sizes of the bulks it gets and the waits it is asked for */
    private static class Fake {
        final List<Integer> sizes = new ArrayList<>();
        final List<Long> waits = new ArrayList<>();
    }

    @Test
    public void testChunksByRowCount() {
        Fake fake = new Fake();
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 0), r -> {
            fake.sizes.add(r.requests().size());
            return allOk(r);
        }).send(requests(250, 20), upload);
        Assert.assertEquals(Arrays.asList(100, 100, 50), fake.sizes);
        Assert.assertEquals(250, upload.getSuccesses().size());
        Assert.assertTrue(upload.getFailures().isEmpty());
    }

    @Test
    public void testAnOpenLoadSendsEachChunkAsSoonAsItIsFull() {
        Fake fake = new Fake();
        Response upload = new Response("upload");
        ChunkedBulkLoader.Chunks chunks = new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 0), r -> {
            fake.sizes.add(r.requests().size());
            return allOk(r);
        }).open(upload);
        requests(201, 20).forEach(chunks::add);
        Assert.assertEquals("the third chunk is not full yet", Arrays.asList(100, 100), fake.sizes);
        chunks.close();
        Assert.assertEquals(Arrays.asList(100, 100, 1), fake.sizes);
        Assert.assertEquals(201, upload.getSuccesses().size());
    }

    @Test
    public void testAFailedChunkIsReportedWithTheTotalOnlyAtClose() {
        int[] calls = {0};
        Response upload = new Response("upload");
        ChunkedBulkLoader.Chunks chunks = new ChunkedBulkLoader(settings(10, Long.MAX_VALUE, 0), r -> {
            if (++calls[0] == 1)
                throw new IllegalStateException("node went away");
            return allOk(r);
        }, ms -> { }).open(upload);
        requests(25, 20).forEach(chunks::add);
        Assert.assertTrue("the total is not known before close", upload.getFailures().isEmpty());
        chunks.close();
        Assert.assertEquals(15, upload.getSuccesses().size());
        Assert.assertEquals(1, upload.getFailures().size());
        Assert.assertTrue(upload.getFailures().get(0).getErrorDescription().contains("bulk 1 of 3 (10 rows)"));
    }

    @Test
    public void testChunksByBytes() {
        List<IndexRequest> requests = requests(10, 100);
        long each = requests.get(0).source().length();
        Fake fake = new Fake();
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(1000, each * 3, 0), r -> {
            fake.sizes.add(r.requests().size());
            return allOk(r);
        }).send(requests, upload);
        Assert.assertEquals(Arrays.asList(3, 3, 3, 1), fake.sizes);
    }

    @Test
    public void testARowLargerThanTheLimitGoesAloneInItsOwnChunk() {
        List<IndexRequest> requests = requests(3, 1000);
        Fake fake = new Fake();
        new ChunkedBulkLoader(settings(1000, 10, 0), r -> {
            fake.sizes.add(r.requests().size());
            return allOk(r);
        }).send(requests, new Response("upload"));
        Assert.assertEquals(Arrays.asList(1, 1, 1), fake.sizes);
    }

    @Test
    public void testNothingToSendSendsNothing() {
        Fake fake = new Fake();
        new ChunkedBulkLoader(settings(10, 1000, 0), r -> {
            fake.sizes.add(1);
            return allOk(r);
        }).send(new ArrayList<>(), new Response("upload"));
        Assert.assertTrue(fake.sizes.isEmpty());
    }

    @Test
    public void testRejectedBulkIsRetriedWithDoublingBackoff() {
        Fake fake = new Fake();
        int[] calls = {0};
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 5), r -> {
            if (calls[0]++ < 3)
                throw rejection();
            return allOk(r);
        }, fake.waits::add).send(requests(5, 20), upload);
        Assert.assertEquals(4, calls[0]);
        Assert.assertEquals(Arrays.asList(10L, 20L, 40L), fake.waits);
        Assert.assertEquals(5, upload.getSuccesses().size());
        Assert.assertTrue(upload.getFailures().isEmpty());
    }

    @Test
    public void testOnlyTheRejectedItemsOfAPartlyAcceptedBulkAreRetried() {
        List<Integer> sizes = new ArrayList<>();
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 3), r -> {
            sizes.add(r.requests().size());
            if (sizes.size() == 1) {
                return new BulkResponse(new BulkItemResponse[]{
                        ok(0, "id0"), rejected(1, "id1"), ok(2, "id2"), rejected(3, "id3")}, 1);
            }
            return allOk(r);
        }, ms -> { }).send(requests(4, 20), upload);
        Assert.assertEquals(Arrays.asList(4, 2), sizes);
        Assert.assertEquals(4, upload.getSuccesses().size());
        Assert.assertTrue(upload.getFailures().isEmpty());
    }

    @Test
    public void testRetriesRunOutAndTheChunkIsReported() {
        int[] calls = {0};
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 2), r -> {
            calls[0]++;
            throw rejection();
        }, ms -> { }).send(requests(5, 20), upload);
        Assert.assertEquals(3, calls[0]);
        Assert.assertEquals(1, upload.getFailures().size());
        Assert.assertTrue(upload.getFailures().get(0).getErrorDescription(), upload.getFailures().get(0).getErrorDescription().contains("bulk 1 of 1 (5 rows)"));
    }

    @Test
    public void testAFailedChunkDoesNotFailTheRowsAlreadyLoaded() {
        int[] calls = {0};
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(10, Long.MAX_VALUE, 0), r -> {
            if (++calls[0] == 2)
                throw new IllegalStateException("node went away");
            return allOk(r);
        }, ms -> { }).send(requests(30, 20), upload);
        Assert.assertEquals(3, calls[0]);
        Assert.assertEquals(20, upload.getSuccesses().size());
        Assert.assertEquals(1, upload.getFailures().size());
        Assert.assertTrue(upload.getFailures().get(0).getErrorDescription().contains("bulk 2 of 3 (10 rows)"));
    }

    @Test
    public void testNotRejectedFailureIsNotRetried() {
        int[] calls = {0};
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 5), r -> {
            calls[0]++;
            throw new IllegalArgumentException("mapping error");
        }, ms -> { }).send(requests(3, 20), upload);
        Assert.assertEquals(1, calls[0]);
        Assert.assertEquals(1, upload.getFailures().size());
    }

    @Test
    public void testItemFailureThatIsNotARejectionIsReportedOnceAndOtherItemsLoad() {
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 3), r ->
                new BulkResponse(new BulkItemResponse[]{ok(0, "id0"), failed(1, "id1", new IllegalStateException("version conflict"))}, 1),
                ms -> { }).send(requests(2, 20), upload);
        Assert.assertEquals(1, upload.getSuccesses().size());
        Assert.assertEquals(1, upload.getFailures().size());
    }

    @Test
    public void testRejectionIsRecognisedThroughACause() {
        Assert.assertTrue(ChunkedBulkLoader.isRejection(new RuntimeException("wrapped", rejection())));
        Assert.assertTrue(ChunkedBulkLoader.isRejection(new RuntimeException("x rejected_execution_exception y")));
        Assert.assertFalse(ChunkedBulkLoader.isRejection(new RuntimeException("boom")));
    }

    @Test
    public void testInterruptWhileWaitingStopsTheRetry() {
        Response upload = new Response("upload");
        new ChunkedBulkLoader(settings(100, Long.MAX_VALUE, 3), r -> {
            throw rejection();
        }, ms -> {
            throw new InterruptedException();
        }).send(requests(2, 20), upload);
        Assert.assertTrue(Thread.interrupted());
        Assert.assertEquals(1, upload.getFailures().size());
    }
}
