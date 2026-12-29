package com.yangdb.fuse.mapping.evidence;

import com.sun.net.httpserver.HttpServer;
import com.yangdb.fuse.mapping.spi.Bucket;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import org.junit.Test;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class OpenSearchEvidenceSourceTest {
    /** Q103: a group of indices of which one maps the field as text still gives evidence for a suggestion */
    @Test
    public void testAnIndexOfTheGroupThatCannotAnswerIsLeftOut() throws Exception {
        byte[] answer = ("{\"took\":1,\"timed_out\":false,\"_shards\":{\"total\":2,\"successful\":1,\"skipped\":0,\"failed\":1},"
                + "\"hits\":{\"total\":{\"value\":3,\"relation\":\"eq\"},\"max_score\":null,\"hits\":[]},\"aggregations\":"
                + "{\"sterms#v\":{\"doc_count_error_upper_bound\":0,\"sum_other_doc_count\":0,\"buckets\":[{\"key\":\"a\",\"doc_count\":3}]}}}")
                .getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try (Client client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY)) {
            OpenSearchEvidenceSource evidence = new OpenSearchEvidenceSource(client);
            List<Bucket> values = evidence.terms("logs-1,logs-2", "service", 10, Collections.emptyMap());
            assertEquals(1, values.size());
            assertEquals(3, evidence.count("logs-1,logs-2"));
        } finally {
            server.stop(0);
        }
    }
}
