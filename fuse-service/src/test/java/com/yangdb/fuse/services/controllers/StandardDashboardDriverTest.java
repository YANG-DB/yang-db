package com.yangdb.fuse.services.controllers;

import com.sun.net.httpserver.HttpServer;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import org.junit.Test;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StandardDashboardDriverTest {
    /** Q103: the chart reads every index of the cluster; one that can't be aggregated doesn't take it down */
    @Test
    public void testElementsCreatedOverTimeLeavesOutAnIndexThatCannotAnswer() throws Exception {
        byte[] answer = ("{\"took\":1,\"timed_out\":false,\"_shards\":{\"total\":2,\"successful\":1,\"skipped\":0,\"failed\":1},"
                + "\"hits\":{\"total\":{\"value\":3,\"relation\":\"eq\"},\"max_score\":null,\"hits\":[]},\"aggregations\":"
                + "{\"date_histogram#graphElementCreatedOverTime\":{\"buckets\":[{\"key\":0,\"doc_count\":3}]}}}")
                .getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        OntologyProvider ontologies = mock(OntologyProvider.class);
        when(ontologies.get(any())).thenReturn(Optional.of(new Ontology()));
        try (Client client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY)) {
            assertEquals(1, new StandardDashboardDriver(client, ontologies, null).graphElementCreated("Dragons").size());
        } finally {
            server.stop(0);
        }
    }
}
