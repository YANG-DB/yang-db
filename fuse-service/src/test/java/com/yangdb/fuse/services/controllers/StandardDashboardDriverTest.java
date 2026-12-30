package com.yangdb.fuse.services.controllers;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import org.junit.Test;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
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

    private static GraphEdgeSchema edgeSchema(String label, String index) {
        IndexPartitions partitions = mock(IndexPartitions.class);
        when(partitions.getIndices()).thenReturn(Collections.singletonList(index));
        GraphEdgeSchema schema = mock(GraphEdgeSchema.class);
        when(schema.getLabel()).thenReturn(label);
        when(schema.getIndexPartitions()).thenReturn(Optional.of(partitions));
        return schema;
    }

    private static GraphVertexSchema vertexSchema(String label, String index) {
        IndexPartitions partitions = mock(IndexPartitions.class);
        when(partitions.getIndices()).thenReturn(Collections.singletonList(index));
        GraphVertexSchema schema = mock(GraphVertexSchema.class);
        when(schema.getLabel()).thenReturn(label);
        when(schema.getIndexPartitions()).thenReturn(Optional.of(partitions));
        return schema;
    }

    /** Q111: one type's count search fails (HTTP 500), the other type's works. */
    private static ObjectNode countWithOneFailingType() throws Exception {
        byte[] answer = ("{\"took\":1,\"timed_out\":false,\"_shards\":{\"total\":1,\"successful\":1,\"skipped\":0,\"failed\":0},"
                + "\"hits\":{\"total\":{\"value\":3,\"relation\":\"eq\"},\"max_score\":null,\"hits\":[]},\"aggregations\":"
                + "{\"sterms#graphElementCount\":{\"doc_count_error_upper_bound\":0,\"sum_other_doc_count\":0,"
                + "\"buckets\":[{\"key\":\"Dragon\",\"doc_count\":3}]}}}").getBytes(StandardCharsets.UTF_8);
        byte[] failure = "{\"error\":{\"type\":\"search_phase_execution_exception\",\"reason\":\"all shards failed\"},\"status\":500}"
                .getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            boolean broken = exchange.getRequestURI().getPath().contains("broken_idx");
            byte[] body = broken ? failure : answer;
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(broken ? 500 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        OntologyProvider ontologies = mock(OntologyProvider.class);
        when(ontologies.get(any())).thenReturn(Optional.of(new Ontology()));
        GraphElementSchemaProvider schemas = mock(GraphElementSchemaProvider.class);
        List<GraphVertexSchema> vertices = Arrays.asList(vertexSchema("Broken", "broken_idx"), vertexSchema("Dragon", "dragon_idx"));
        when(schemas.getVertexSchemas()).thenReturn(vertices);
        List<GraphEdgeSchema> edges = Arrays.asList(edgeSchema("BrokenEdge", "broken_idx"), edgeSchema("Fire", "fire_idx"));
        when(schemas.getEdgeSchemas()).thenReturn(edges);
        GraphElementSchemaProviderFactory factory = mock(GraphElementSchemaProviderFactory.class);
        when(factory.get(any())).thenReturn(schemas);
        try (Client client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY)) {
            return new StandardDashboardDriver(client, ontologies, factory).graphElementCount("Dragons");
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void testElementCountStillCountsTheTypesWhoseSearchWorks() throws Exception {
        ObjectNode answer = countWithOneFailingType();
        assertEquals(3, answer.get("Dragon").get("Dragon").asInt());
    }

    @Test
    public void testElementCountNamesTheTypeWhoseSearchFailedInsteadOfAnEmptyObject() throws Exception {
        ObjectNode failed = (ObjectNode) countWithOneFailingType().get("Broken");
        assertEquals("Broken", failed.get("error").get("type").asText());
        assertTrue(failed.get("error").get("message").asText().contains("all shards failed"));
        assertEquals(1, failed.size());
    }

    @Test
    public void testElementCountNamesAnEdgeTypeWhoseSearchFailed() throws Exception {
        ObjectNode answer = countWithOneFailingType();
        assertEquals("BrokenEdge", answer.get("BrokenEdge").get("error").get("type").asText());
        assertEquals(3, answer.get("Fire").get("Dragon").asInt());
        assertTrue(!answer.get("Dragon").has("error"));
    }
}
