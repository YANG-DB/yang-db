package com.yangdb.fuse.executor.ontology.schema.load;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import com.yangdb.fuse.opensearch.client.OpenSearchAuth;
import org.apache.hc.core5.http.HttpHost;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Q49: the bulk-load profile through the REST bridge ({@code ClientFactory.remote}), the client a remote or AWS cluster
 * uses. A stub HTTP server plays the cluster and records every request. Before the fix the bridge had no
 * update-settings (nor force-merge) handler, so {@code PUT /<index>/_settings} was never sent and the profile only
 * logged {@code UnsupportedOperationException: indices:admin/settings/update}.
 */
public class ClientIndexOpsBridgeTest {
    private static final String INDEX = "people";

    private HttpServer server;
    private final List<String> received = Collections.synchronizedList(new ArrayList<>());
    private final List<String> authorizations = Collections.synchronizedList(new ArrayList<>());

    @Before
    public void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
    }

    @After
    public void stopStub() {
        server.stop(0);
    }

    /** a minimal cluster: the index has refresh_interval 30s and 1 replica, no marker document yet */
    private void answer(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String body;
        try (InputStream in = exchange.getRequestBody()) {
            body = new String(readAll(in), StandardCharsets.UTF_8);
        }
        received.add(method + " " + path + (body.isEmpty() ? "" : " " + body));
        authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
        int status = 200;
        String answer;
        String shards = "\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}";
        if (path.endsWith("/_settings") && method.equals("GET")) {
            answer = "{\"" + INDEX + "\":{\"settings\":{\"index\":{\"refresh_interval\":\"30s\",\"number_of_replicas\":\"1\"}}}}";
        } else if (path.endsWith("/_settings")) {
            answer = "{\"acknowledged\":true}";
        } else if (path.startsWith("/" + ClientIndexOps.MARKER_INDEX + "/_doc/") && method.equals("GET")) {
            status = 404;
            answer = "{\"_index\":\"" + ClientIndexOps.MARKER_INDEX + "\",\"_id\":\"" + INDEX + "\",\"found\":false}";
        } else if (path.startsWith("/" + ClientIndexOps.MARKER_INDEX + "/_doc/")) {
            String result = method.equals("DELETE") ? "deleted" : "created";
            answer = "{\"_index\":\"" + ClientIndexOps.MARKER_INDEX + "\",\"_id\":\"" + INDEX + "\",\"_version\":1,"
                    + "\"result\":\"" + result + "\"," + shards + ",\"_seq_no\":0,\"_primary_term\":1}";
        } else if (path.endsWith("/_forcemerge") || path.endsWith("/_refresh")) {
            answer = "{" + shards + "}";
        } else {
            status = 400;
            answer = "{\"error\":\"unexpected " + method + " " + path + "\",\"status\":400}";
        }
        byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private Client basicAuthBridge() {
        Settings settings = Settings.builder()
                .put(OpenSearchAuth.TYPE, "basic")
                .put(OpenSearchAuth.USERNAME, "yangdb")
                .put(OpenSearchAuth.PASSWORD, "s3cr3t")
                .build();
        HttpHost stub = new HttpHost("http", "127.0.0.1", server.getAddress().getPort());
        return ClientFactory.remote(Collections.singletonList(stub), settings);
    }

    private List<String> settingsPuts() {
        return received.stream().filter(r -> r.startsWith("PUT /" + INDEX + "/_settings")).collect(Collectors.toList());
    }

    @Test
    public void testFailedLoadThroughTheBridgeSendsTheProfileAndRestoresIt() {
        try (Client client = basicAuthBridge()) {
            try {
                new LoadProfile(new ClientIndexOps(client), new LoadSettings(10, 1000, 1, 1, true, true))
                        .around(Collections.singletonList(INDEX), () -> {
                            throw new IllegalStateException("load failed");
                        });
                Assert.fail("the load's exception must propagate");
            } catch (IllegalStateException expected) {
                Assert.assertEquals("load failed", expected.getMessage());
            }
        }
        List<String> puts = settingsPuts();
        Assert.assertEquals(received.toString(), 2, puts.size());
        String profile = puts.get(0);
        Assert.assertTrue(profile, profile.contains("\"refresh_interval\":\"-1\""));
        Assert.assertTrue(profile, profile.contains("\"number_of_replicas\":\"0\""));
        String restore = puts.get(1);
        Assert.assertTrue(restore, restore.contains("\"refresh_interval\":\"30s\""));
        Assert.assertTrue(restore, restore.contains("\"number_of_replicas\":\"1\""));
        Assert.assertTrue("the marker is written before the profile and deleted after the restore: " + received,
                indexOf("PUT /" + ClientIndexOps.MARKER_INDEX) < received.indexOf(profile)
                        && received.indexOf(restore) < indexOf("DELETE /" + ClientIndexOps.MARKER_INDEX));
        Assert.assertTrue(received.toString(), indexOf("POST /" + INDEX + "/_refresh") > received.indexOf(restore));
        Assert.assertTrue(received.toString(), indexOf("POST /" + INDEX + "/_forcemerge") > received.indexOf(restore));
        String basic = "Basic " + Base64.getEncoder().encodeToString("yangdb:s3cr3t".getBytes(StandardCharsets.UTF_8));
        for (String authorization : authorizations) {
            Assert.assertEquals("every bridge call, settings included, carries the credentials", basic, authorization);
        }
    }

    @Test
    public void testRestoreOfAnUnsetRefreshIntervalSendsNull() {
        try (Client client = basicAuthBridge()) {
            new ClientIndexOps(client).restore(INDEX, new LoadProfile.Original(null, 2));
        }
        List<String> puts = settingsPuts();
        Assert.assertEquals(received.toString(), 1, puts.size());
        Assert.assertTrue(puts.get(0), puts.get(0).contains("\"refresh_interval\":null"));
        Assert.assertTrue(puts.get(0), puts.get(0).contains("\"number_of_replicas\":\"2\""));
    }

    private int indexOf(String prefix) {
        for (int i = 0; i < received.size(); i++) {
            if (received.get(i).startsWith(prefix))
                return i;
        }
        return -1;
    }
}
