package com.yangdb.fuse.opensearch.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.OpenSearchStatusException;
import org.opensearch.action.get.MultiGetItemResponse;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.core.rest.RestStatus;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.transport.client.Client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Q103: OpenSearch answers a search HTTP 200 with the hits it has when a shard failed or time ran out. The real client
 * reads such answers from a stub server; each must be an error, not a smaller result.
 */
public class IncompleteSearchTest {
    private static final String HITS = "\"hits\":{\"total\":{\"value\":1,\"relation\":\"eq\"},\"max_score\":1.0,"
            + "\"hits\":[{\"_index\":\"idx\",\"_id\":\"1\",\"_score\":1.0,\"_source\":{}}]}";
    private static final String REASON = "\"failures\":[{\"shard\":2,\"index\":\"idx\",\"node\":\"n\",\"reason\":"
            + "{\"type\":\"rejected_execution_exception\",\"reason\":\"search queue full\"}}]";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private String answer;
    private HttpServer server;
    private Client client;

    @Before
    public void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            exchange.getRequestBody().readAllBytes();
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY);
    }

    @After
    public void stopStub() {
        client.close();
        server.stop(0);
    }

    @Test
    public void testAFailedShardIsAnErrorThatSaysHowManyAndWhy() {
        answer = answer(false, "\"total\":5,\"successful\":4,\"skipped\":0,\"failed\":1," + REASON, "");
        assertIncomplete(() -> client.prepareSearch("idx").get(), "1 of 5 shards", "search queue full");
    }

    @Test
    public void testATimedOutSearchIsAnError() {
        answer = answer(true, shards(5, 5, 0, 0), "");
        assertIncomplete(() -> client.prepareSearch("idx").get(), "timed out");
    }

    /** the index of one shard deleted during the search: callers read an IndexNotFoundException as "nothing stored" */
    @Test
    public void testAShardWhoseIndexIsGoneIsNotAMissingIndex() {
        answer = answer(false, shards(5, 4, 0, 1), "").replace("rejected_execution_exception", "index_not_found_exception")
                .replace("search queue full", "no such index [idx]");
        assertIncomplete(() -> client.prepareSearch("idx").get(), "1 of 5 shards", "no such index [idx]");
    }

    /** a shard without any active copy (a red index) is not in {@code failed}: only successful is below total */
    @Test
    public void testAShardWithNoActiveCopyIsAnErrorThoughNoneIsCountedAsFailed() {
        answer = answer(false, shards(5, 4, 0, 0), "");
        assertIncomplete(() -> client.prepareSearch("idx").get(), "1 of 5 shards");
    }

    @Test
    public void testAnIncompleteScrollPageIsAnError() {
        answer = answer(false, shards(5, 4, 0, 1), "\"_scroll_id\":\"s1\",");
        assertIncomplete(() -> client.prepareSearchScroll("s1").setScroll(TimeValue.timeValueMinutes(1)).get(), "1 of 5 shards");
        assertEquals("its caller has the id and clears it", 1, requests.size());
    }

    /** the caller never gets the id of the scroll such a search opened, so the client clears it */
    @Test
    public void testAScrollOpenedByAnIncompleteSearchIsCleared() throws InterruptedException {
        answer = answer(false, shards(5, 4, 0, 1), "\"_scroll_id\":\"s1\",");
        assertIncomplete(() -> client.prepareSearch("idx").setScroll(TimeValue.timeValueMinutes(1)).get(), "1 of 5 shards");
        for (int i = 0; i < 100 && requests.size() < 2; i++) {
            Thread.sleep(50);
        }
        assertEquals("DELETE /_search/scroll", requests.get(1));
    }

    @Test
    public void testAnIncompleteItemOfAMultiSearchIsAnError() {
        answer = "{\"took\":1,\"responses\":[" + item(shards(5, 5, 0, 0)) + "," + item(shards(5, 4, 0, 1)) + "]}";
        assertIncomplete(() -> client.prepareMultiSearch().add(client.prepareSearch("idx"))
                .add(client.prepareSearch("idx")).get(), "1 of 5 shards");
    }

    /** skipped shards can't match and are counted as successful; a failed copy whose replica answered isn't reported */
    @Test
    public void testACompleteAnswerIsReturnedAlsoWithSkippedShards() {
        answer = answer(false, shards(5, 5, 3, 0), "");
        SearchResponse response = client.prepareSearch("idx").get();
        assertEquals(1, response.getHits().getHits().length);
        assertEquals(3, response.getSkippedShards());
    }

    @Test
    public void testASearchOfNoIndexIsComplete() {
        answer = answer(false, shards(0, 0, 0, 0), "");
        assertEquals(0, client.prepareSearch("nothing-*").get().getTotalShards());
    }

    @Test
    public void testASearchThatAllowsPartialResultsGetsThem() {
        answer = answer(true, shards(5, 4, 0, 1), "");
        assertEquals(1, client.prepareSearch().setAllowPartialSearchResults(true).get().getHits().getHits().length);
    }

    /** Q112: a multi-get answers 200 too; its caller tells an index that isn't there yet from a read that failed */
    @Test
    public void testAFailedItemOfAMultiGetHasTheTypeOfItsError() {
        answer = "{\"docs\":[" + failedGet("index_not_found_exception", "no such index [idx]") + ","
                + failedGet("no_shard_available_action_exception", "no shard available") + "]}";
        MultiGetItemResponse[] items = client.prepareMultiGet().add("idx", "1").add("idx", "1").get().getResponses();
        assertEquals("idx", ((IndexNotFoundException) items[0].getFailure().getFailure()).getIndex().getName());
        assertEquals("1", items[0].getFailure().getId());
        assertFalse(items[1].getFailure().getFailure() instanceof IndexNotFoundException);
        assertTrue(items[1].getFailure().getMessage(), items[1].getFailure().getMessage().contains("no shard available"));
    }

    private static String failedGet(String type, String reason) {
        String error = "\"type\":\"" + type + "\",\"reason\":\"" + reason + "\"";
        return "{\"_index\":\"idx\",\"_id\":\"1\",\"error\":{\"root_cause\":[{" + error + "}]," + error + "}}";
    }

    private static void assertIncomplete(Runnable search, String... said) {
        try {
            search.run();
        } catch (OpenSearchStatusException e) {
            assertEquals(RestStatus.SERVICE_UNAVAILABLE, e.status());
            for (String part : said) {
                assertTrue(e.getMessage(), e.getMessage().contains(part));
            }
            return;
        }
        fail("an incomplete search was answered as a complete one");
    }

    private static String shards(int total, int successful, int skipped, int failed) {
        return "\"total\":" + total + ",\"successful\":" + successful + ",\"skipped\":" + skipped + ",\"failed\":" + failed
                + (failed > 0 ? "," + REASON : "");
    }

    private static String answer(boolean timedOut, String shards, String scrollId) {
        return "{" + scrollId + "\"took\":1,\"timed_out\":" + timedOut + ",\"_shards\":{" + shards + "}," + HITS + "}";
    }

    private static String item(String shards) {
        return "{\"took\":1,\"timed_out\":false,\"_shards\":{" + shards + "}," + HITS + ",\"status\":200}";
    }
}
