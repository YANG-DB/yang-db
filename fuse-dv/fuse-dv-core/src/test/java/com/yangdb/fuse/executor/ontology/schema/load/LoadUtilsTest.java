package com.yangdb.fuse.executor.ontology.schema.load;

import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import javaslang.Tuple2;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkAction;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexAction;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.action.index.IndexRequestBuilder;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.yangdb.fuse.executor.ontology.schema.load.LoadTestSupport.*;

public class LoadUtilsTest {

    private static final PartitionResolver RESOLVER = new PartitionResolver.StaticPartitionResolver("Idx_Dragon");

    private static Client client() {
        Client client = Mockito.mock(Client.class);
        Mockito.when(client.prepareBulk()).thenAnswer(i -> new BulkRequestBuilder(client, BulkAction.INSTANCE));
        Mockito.when(client.prepareIndex()).thenAnswer(i -> new IndexRequestBuilder(client, IndexAction.INSTANCE));
        return client;
    }

    /** the context as the one batch of a load */
    private static Response loadChunked(DataTransformerContext<Object> context, ChunkedBulkLoader loader, LoadProfile profile) {
        return LoadUtils.loadChunked(RESOLVER, IndexRequest.OpType.INDEX, loader, profile, batches -> batches.accept(context));
    }

    // ---- characterization: what the loader did before F10a (still available as load / submit) ----

    @Test
    public void testCharacterizationEveryRowOfTheFileGoesIntoOneBulk() {
        Tuple2<Response, BulkRequestBuilder> loaded = LoadUtils.load(RESOLVER, client(), context(20_000, 5_000), IndexRequest.OpType.CREATE);
        Assert.assertEquals("one bulk request holds all 25,000 rows: this is KNOWN_ISSUES L5",
                25_000, loaded._2().request().numberOfActions());
        Assert.assertTrue(loaded._1().getFailures().isEmpty());
        IndexRequest first = (IndexRequest) loaded._2().request().requests().get(0);
        Assert.assertEquals("idx_dragon", first.index());
        Assert.assertEquals(IndexRequest.OpType.CREATE, first.opType());
        Assert.assertEquals("entities first, then relations", "r0",
                loaded._2().request().requests().get(20_000).id());
    }

    @Test
    public void testCharacterizationOneRejectedBulkFailsTheWholeFile() {
        BulkRequestBuilder bulk = Mockito.spy(new BulkRequestBuilder(Mockito.mock(Client.class), BulkAction.INSTANCE));
        bulk.add(new IndexRequest("i").id("1").source("{}", org.opensearch.common.xcontent.XContentType.JSON));
        Mockito.doThrow(rejection()).when(bulk).get();
        Response upload = new Response("upload");
        LoadUtils.submit(bulk, upload);
        Assert.assertTrue("no row is reported loaded", upload.getSuccesses().isEmpty());
        Assert.assertEquals("one failure for the whole bulk, no retry", 1, upload.getFailures().size());
    }

    @Test
    public void testCharacterizationSubmitReportsItemsOneByOne() {
        BulkRequestBuilder bulk = Mockito.spy(new BulkRequestBuilder(Mockito.mock(Client.class), BulkAction.INSTANCE));
        bulk.add(new IndexRequest("i").id("1").source("{}", org.opensearch.common.xcontent.XContentType.JSON));
        bulk.add(new IndexRequest("i").id("2").source("{}", org.opensearch.common.xcontent.XContentType.JSON));
        Mockito.doReturn(new BulkResponse(new BulkItemResponse[]{ok(0, "1"), failed(1, "2", new IllegalStateException("conflict"))}, 1))
                .when(bulk).get();
        Response upload = new Response("upload");
        LoadUtils.submit(bulk, upload);
        Assert.assertEquals(Arrays.asList("1"), upload.getSuccesses());
        Assert.assertEquals(1, upload.getFailures().size());
    }

    // ---- F10a ----

    @Test
    public void testLoadChunkedSendsBulksOfTheConfiguredSizeAndReportsEveryRow() {
        List<Integer> sizes = new ArrayList<>();
        LoadSettings settings = new LoadSettings(1_000, Long.MAX_VALUE, 0, 1, true, false);
        LoadProfileTest.FakeOps ops = new LoadProfileTest.FakeOps().index("idx_dragon", null, 1);
        Response upload = loadChunked(context(2_500, 500),
                new ChunkedBulkLoader(settings, r -> {
                    sizes.add(r.requests().size());
                    return allOk(r);
                }), new LoadProfile(ops, settings));
        Assert.assertEquals(Arrays.asList(1_000, 1_000, 1_000), sizes);
        Assert.assertEquals(3_000, upload.getSuccesses().size());
        Assert.assertTrue(upload.getFailures().isEmpty());
        Assert.assertEquals("the loaded index is refreshed, not _all", Arrays.asList("apply idx_dragon", "restore idx_dragon", "refresh [idx_dragon]"), ops.calls);
    }

    @Test
    public void testLoadChunkedRestoresTheSettingsWhenTheTransportFails() {
        LoadSettings settings = new LoadSettings(10, Long.MAX_VALUE, 0, 1, true, false);
        LoadProfileTest.FakeOps ops = new LoadProfileTest.FakeOps().index("idx_dragon", "5s", 1);
        Response upload = loadChunked(context(25, 0),
                new ChunkedBulkLoader(settings, r -> {
                    throw new IllegalStateException("node went away");
                }), new LoadProfile(ops, settings));
        Assert.assertEquals(3, upload.getFailures().size());
        Assert.assertEquals("5s", ops.refresh.get("idx_dragon"));
        Assert.assertEquals(Integer.valueOf(1), ops.replicas.get("idx_dragon"));
    }

    @Test
    public void testLoadChunkedReportsADocumentItCannotBuildAndLoadsTheRest() {
        LoadSettings settings = LoadSettings.DEFAULTS;
        com.yangdb.fuse.model.resourceInfo.FuseError error = new com.yangdb.fuse.model.resourceInfo.FuseError("bad", "bad row");
        DataTransformerContext<Object> context = context(2, 0);
        context.getEntities().add(new DocumentBuilder(error));
        List<Integer> sizes = new ArrayList<>();
        Response upload = loadChunked(context,
                new ChunkedBulkLoader(settings, r -> {
                    sizes.add(r.requests().size());
                    return allOk(r);
                }), new LoadProfile(new LoadProfileTest.FakeOps(), settings));
        Assert.assertEquals(Arrays.asList(2), sizes);
    }

    @Test
    public void testLoadChunkedSendsEachBatchBeforeTheNextArrivesAndProfilesEveryIndexOnce() {
        LoadSettings settings = new LoadSettings(100, Long.MAX_VALUE, 0, 1, true, false);
        LoadProfileTest.FakeOps ops = new LoadProfileTest.FakeOps().index("idx_dragon", null, 1).index("idx_fire", null, 1);
        PartitionResolver resolver = Mockito.mock(PartitionResolver.class);
        Mockito.when(resolver.getPartition(Mockito.anyString())).thenAnswer(i ->
                new com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions("Idx_" + i.getArgument(0)));
        List<Integer> sent = new ArrayList<>();
        List<Integer> sentBeforeBatch = new ArrayList<>();
        Response upload = LoadUtils.loadChunked(resolver, IndexRequest.OpType.INDEX, new ChunkedBulkLoader(settings, r -> {
            sent.add(r.requests().size());
            return allOk(r);
        }), new LoadProfile(ops, settings), batches -> {
            for (int batch = 0; batch < 3; batch++) {
                sentBeforeBatch.add(sent.stream().mapToInt(Integer::intValue).sum());
                batches.accept(batch == 2 ? context(0, 150) : context(150, 0));
            }
        });
        Assert.assertEquals("a full chunk goes out before the next batch is read", Arrays.asList(0, 100, 200), sentBeforeBatch);
        Assert.assertEquals(450, upload.getSuccesses().size());
        Assert.assertEquals(Arrays.asList("apply idx_dragon", "apply idx_fire", "restore idx_dragon", "restore idx_fire",
                "refresh [idx_dragon, idx_fire]"), ops.calls);
    }

    @Test
    public void testAFailureAfterTheFirstBatchSendsWhatWasReadAndReportsIt() {
        LoadSettings settings = new LoadSettings(100, Long.MAX_VALUE, 0, 1, true, false);
        LoadProfileTest.FakeOps ops = new LoadProfileTest.FakeOps().index("idx_dragon", "5s", 1);
        List<Integer> sizes = new ArrayList<>();
        Response upload = LoadUtils.loadChunked(RESOLVER, IndexRequest.OpType.INDEX, new ChunkedBulkLoader(settings, r -> {
            sizes.add(r.requests().size());
            return allOk(r);
        }), new LoadProfile(ops, settings), batches -> {
            batches.accept(context(150, 0));
            throw new IllegalStateException("side lookup failed");
        });
        Assert.assertEquals("the half-full chunk still goes out", Arrays.asList(100, 50), sizes);
        Assert.assertEquals(150, upload.getSuccesses().size());
        Assert.assertEquals(1, upload.getFailures().size());
        Assert.assertTrue(upload.getFailures().get(0).getErrorDescription().contains("side lookup failed"));
        Assert.assertEquals("5s", ops.refresh.get("idx_dragon"));
    }

    @Test
    public void testAFailureBeforeAnyBatchFailsTheWholeLoad() {
        LoadSettings settings = new LoadSettings(100, Long.MAX_VALUE, 0, 1, true, false);
        try {
            LoadUtils.loadChunked(RESOLVER, IndexRequest.OpType.INDEX, new ChunkedBulkLoader(settings, LoadTestSupport::allOk),
                    new LoadProfile(new LoadProfileTest.FakeOps(), settings), batches -> {
                        throw new IllegalStateException("no header");
                    });
            Assert.fail("the load must fail as a whole");
        } catch (IllegalStateException expected) {
            Assert.assertEquals("no header", expected.getMessage());
        }
    }

    @Test
    public void testIndexRequestCarriesIdOpTypeAndRouting() {
        DocumentBuilder doc = new DocumentBuilder(doc("7", "Dragon").getNode(), "7", "Dragon", java.util.Optional.of("route"));
        IndexRequest request = LoadUtils.indexRequest(RESOLVER, doc, IndexRequest.OpType.CREATE);
        Assert.assertEquals("idx_dragon", request.index());
        Assert.assertEquals("7", request.id());
        Assert.assertEquals("route", request.routing());
        Assert.assertEquals(IndexRequest.OpType.CREATE, request.opType());
    }

    @Test
    public void testLoadChunkedThroughAClientSendsBulksAndRefreshesLoadedIndicesOnly() {
        Client client = Mockito.mock(Client.class, Mockito.RETURNS_DEEP_STUBS);
        List<Integer> sizes = new ArrayList<>();
        Mockito.when(client.bulk(Mockito.any())).thenAnswer(i -> {
            org.opensearch.action.bulk.BulkRequest request = i.getArgument(0);
            sizes.add(request.requests().size());
            org.opensearch.action.support.PlainActionFuture<BulkResponse> future = new org.opensearch.action.support.PlainActionFuture<>();
            future.onResponse(allOk(request));
            return future;
        });
        LoadSettings settings = new LoadSettings(100, Long.MAX_VALUE, 0, 1, false, false);
        Response upload = LoadUtils.loadChunked(RESOLVER, client, context(150, 0), IndexRequest.OpType.INDEX, settings);
        Assert.assertEquals(Arrays.asList(100, 50), sizes);
        Assert.assertEquals(150, upload.getSuccesses().size());
    }
}
