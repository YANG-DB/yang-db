package com.yangdb.fuse.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The streamable HTTP transport end to end: a real Jetty, a fake engine for the credential check, FakeApi for tools. */
public class McpHttpServerTest {
    private static final String GOOD_KEY = "ApiKey ydb_good_secret";
    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
            + "\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}}";

    private HttpServer engine;
    private final List<String> whoamiCalls = Collections.synchronizedList(new ArrayList<>());
    private volatile String whoamiAnswer = "{\"name\":\"agent\",\"role\":\"read\",\"type\":\"api_key\"}";
    private FakeApi api;
    private McpHttpServer server;
    private final HttpClient client = HttpClient.newHttpClient();

    @Before
    public void setUp() throws Exception {
        engine = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        engine.createContext("/fuse/auth/whoami", exchange -> {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            whoamiCalls.add(String.valueOf(auth));
            boolean ok = GOOD_KEY.equals(auth);
            byte[] body = (ok ? whoamiAnswer : "{\"error\":\"unauthorized\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(ok ? 200 : 401, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        engine.start();
        api = new FakeApi();
        server = start(new McpHttpServer.Settings("127.0.0.1", 0, McpHttpServer.Auth.ENGINE,
                List.of("http://localhost:3000"), McpHttpServer.Settings.LOOPBACK_HOSTS));
    }

    private McpHttpServer start(McpHttpServer.Settings settings) throws Exception {
        McpJsonMapper json = McpJsonDefaults.getMapper();
        HttpYangDbApi engineApi = new HttpYangDbApi("http://127.0.0.1:" + engine.getAddress().getPort(), null, Duration.ofSeconds(5));
        YangDbTools tools = new YangDbTools(api);
        return McpHttpServer.start(settings, engineApi, json, spec -> YangDbMcpServer.configure(spec, tools, null, json));
    }

    @After
    public void tearDown() throws Exception {
        server.close();
        engine.stop(0);
    }

    private HttpRequest.Builder post(String body, String sessionId) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.ENDPOINT))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Authorization", GOOD_KEY)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (sessionId != null) {
            b.header("Mcp-Session-Id", sessionId).header("MCP-Protocol-Version", "2025-11-25");
        }
        return b;
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** initialize, then the initialized notification; returns the session id */
    private String initialize() throws Exception {
        HttpResponse<String> init = send(post(INITIALIZE, null).build());
        Assert.assertEquals(init.body(), 200, init.statusCode());
        String sessionId = init.headers().firstValue("Mcp-Session-Id").orElseThrow(AssertionError::new);
        HttpResponse<String> initialized = send(post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", sessionId).build());
        Assert.assertEquals(202, initialized.statusCode());
        return sessionId;
    }

    @Test
    public void testInitializeAnswersTheServerInfoAndASessionId() throws Exception {
        HttpResponse<String> response = send(post(INITIALIZE, null).build());
        Assert.assertEquals(200, response.statusCode());
        Assert.assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        Assert.assertTrue(response.body(), response.body().contains("\"name\":\"yang-db\"") && response.body().contains("\"protocolVersion\":\"2025-11-25\""));
        String sessionId = response.headers().firstValue("Mcp-Session-Id").orElseThrow(AssertionError::new);
        Assert.assertTrue(sessionId, sessionId.chars().allMatch(c -> c >= 0x21 && c <= 0x7E));
        Assert.assertEquals("the credential is checked with the engine", List.of(GOOD_KEY), whoamiCalls);
    }

    @Test
    public void testToolsListOverHttpListsTheReadOnlyTools() throws Exception {
        String sessionId = initialize();
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", sessionId).build());
        Assert.assertEquals(200, response.statusCode());
        Assert.assertEquals("text/event-stream", response.headers().firstValue("Content-Type").orElse("").split(";")[0]);
        for (String tool : List.of("list_ontologies", "get_ontology", "run_cypher", "explain_cypher", "list_projections", "read_projection", "aggregate_projection")) {
            Assert.assertTrue(tool, response.body().contains("\"name\":\"" + tool + "\""));
        }
        Assert.assertTrue(response.body(), response.body().contains("\"id\":2"));
    }

    @Test
    public void testToolCallOverHttpReturnsTheServiceAnswer() throws Exception {
        api.answers.put("/fuse/catalog/ontology", "[{\"ont\":\"Dragons\"}]");
        String sessionId = initialize();
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"list_ontologies\",\"arguments\":{}}}", sessionId).build());
        Assert.assertEquals(200, response.statusCode());
        Assert.assertTrue(response.body(), response.body().contains("\"isError\":false"));
        Assert.assertTrue(api.calls.toString(), api.calls.contains("GET /fuse/catalog/ontology"));
    }

    /** the body is one JSON-RPC 2.0 error with a null id and nothing of the JVM (Q74) */
    private void assertCleanJsonRpcError(int status, HttpResponse<String> response) throws Exception {
        Assert.assertEquals(response.body(), status, response.statusCode());
        Assert.assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        JsonNode body = new ObjectMapper().readTree(response.body());
        Assert.assertEquals("2.0", body.path("jsonrpc").asText());
        Assert.assertTrue(response.body(), body.has("id") && body.get("id").isNull());
        Assert.assertTrue(response.body(), body.path("error").path("code").isInt() && !body.path("error").path("message").asText().isEmpty());
        Assert.assertTrue(response.body(), response.body().length() < 500);
        for (String leak : List.of("Exception", ".java", "at io.", "at org.", "jdk", "stackTrace")) {
            Assert.assertFalse(leak + " in " + response.body(), response.body().contains(leak));
        }
    }

    @Test
    public void testARequestWithoutASessionIsACleanJsonRpcError400() throws Exception {
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", null).build());
        assertCleanJsonRpcError(400, response);
        Assert.assertEquals(-32600, new ObjectMapper().readTree(response.body()).path("error").path("code").asInt());
    }

    @Test
    public void testAnUnknownSessionIsACleanJsonRpcError404() throws Exception {
        assertCleanJsonRpcError(404, send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", "no-such-session").build()));
    }

    @Test
    public void testMalformedJsonIsACleanJsonRpcError400() throws Exception {
        assertCleanJsonRpcError(400, send(post("{not json", null).build()));
    }

    @Test
    public void testAGetWithoutASessionIsACleanJsonRpcError400() throws Exception {
        HttpRequest get = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.ENDPOINT))
                .header("Accept", "text/event-stream").header("Authorization", GOOD_KEY).GET().build();
        assertCleanJsonRpcError(400, send(get));
    }

    @Test
    public void testDeleteEndsTheSession() throws Exception {
        String sessionId = initialize();
        HttpResponse<String> delete = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.ENDPOINT))
                .header("Authorization", GOOD_KEY).header("Mcp-Session-Id", sessionId).DELETE().build());
        Assert.assertEquals(200, delete.statusCode());
        HttpResponse<String> after = send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", sessionId).build());
        Assert.assertEquals(404, after.statusCode());
    }

    @Test
    public void testABadOriginIsRefusedBeforeTheEngineIsAsked() throws Exception {
        HttpResponse<String> bad = send(post(INITIALIZE, null).header("Origin", "http://evil.example").build());
        Assert.assertEquals(403, bad.statusCode());
        Assert.assertTrue(bad.body(), bad.body().contains("\"jsonrpc\":\"2.0\"") && bad.body().contains("\"id\":null"));
        Assert.assertTrue(whoamiCalls.isEmpty());
        HttpResponse<String> allowed = send(post(INITIALIZE, null).header("Origin", "http://localhost:3000").build());
        Assert.assertEquals(200, allowed.statusCode());
    }

    @Test
    public void testAForeignHostHeaderIsRefused() throws Exception {
        // DNS rebinding: a browser sends the attacker's name as Host; java.net.http will not set Host, so write the request
        String body = INITIALIZE;
        String request = "POST " + McpHttpServer.ENDPOINT + " HTTP/1.1\r\nHost: rebound.example:" + server.port()
                + "\r\nAuthorization: " + GOOD_KEY + "\r\nContent-Type: application/json\r\nAccept: application/json, text/event-stream"
                + "\r\nContent-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\nConnection: close\r\n\r\n" + body;
        try (Socket socket = new Socket("127.0.0.1", server.port())) {
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = socket.getInputStream();
            String statusLine = new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\r\n")[0];
            Assert.assertTrue(statusLine, statusLine.contains(" 421"));
        }
        Assert.assertTrue(whoamiCalls.isEmpty());
    }

    @Test
    public void testAnUnsupportedHttpMethodIs405() throws Exception {
        HttpResponse<String> put = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.ENDPOINT))
                .header("Authorization", GOOD_KEY).PUT(HttpRequest.BodyPublishers.ofString("{}")).build());
        Assert.assertEquals(405, put.statusCode());
    }

    @Test
    public void testAnUnknownJsonRpcMethodIsMethodNotFound() throws Exception {
        String sessionId = initialize();
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/delete\"}", sessionId).build());
        Assert.assertTrue(response.body(), response.body().contains("-32601"));
    }

    @Test
    public void testMalformedJsonIs400() throws Exception {
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":", null).build());
        Assert.assertEquals(400, response.statusCode());
    }

    @Test
    public void testAnUnsupportedProtocolVersionInASessionIs400() throws Exception {
        String sessionId = initialize();
        HttpResponse<String> response = send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", null)
                .header("Mcp-Session-Id", sessionId).header("MCP-Protocol-Version", "1999-01-01").build());
        Assert.assertEquals(400, response.statusCode());
        Assert.assertTrue(response.body(), response.body().contains("2025-11-25"));
    }

    @Test
    public void testAMissingOrRefusedCredentialIs401() throws Exception {
        HttpResponse<String> missing = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + McpHttpServer.ENDPOINT))
                .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE)).build());
        Assert.assertEquals(401, missing.statusCode());
        Assert.assertTrue(missing.headers().firstValue("WWW-Authenticate").orElse("").contains("ApiKey"));
        Assert.assertTrue("no engine call without a credential", whoamiCalls.isEmpty());

        HttpResponse<String> refused = send(post(INITIALIZE, null).setHeader("Authorization", "ApiKey ydb_bad").build());
        Assert.assertEquals(401, refused.statusCode());
        Assert.assertEquals(List.of("ApiKey ydb_bad"), whoamiCalls);
    }

    @Test
    public void testAnEngineWithAuthenticationOffIsRefusedNotTrusted() throws Exception {
        whoamiAnswer = "{\"name\":\"anonymous\",\"authenticated\":false}";
        HttpResponse<String> response = send(post(INITIALIZE, null).build());
        Assert.assertEquals(401, response.statusCode());
        Assert.assertTrue(response.body(), response.body().contains("authentication off"));
    }

    @Test
    public void testAnUnreachableEngineIs502() throws Exception {
        engine.stop(0);
        HttpResponse<String> response = send(post(INITIALIZE, null).build());
        Assert.assertEquals(502, response.statusCode());
    }

    @Test
    public void testAuthNoneSkipsTheEngine() throws Exception {
        server.close();
        server = start(new McpHttpServer.Settings("127.0.0.1", 0, McpHttpServer.Auth.NONE, List.of(), McpHttpServer.Settings.LOOPBACK_HOSTS));
        HttpResponse<String> response = send(post(INITIALIZE, null).setHeader("Authorization", "anything").build());
        Assert.assertEquals(200, response.statusCode());
        Assert.assertTrue(whoamiCalls.isEmpty());
    }

    @Test
    public void testSettingsDefaultToLoopbackWithEngineAuthAndNoBrowserOrigins() {
        McpHttpServer.Settings settings = McpHttpServer.Settings.fromEnvironment(Map.of());
        Assert.assertEquals("127.0.0.1", settings.host());
        Assert.assertEquals(8899, settings.port());
        Assert.assertEquals(McpHttpServer.Auth.ENGINE, settings.auth());
        Assert.assertEquals(List.of(), settings.allowedOrigins());
        Assert.assertEquals(McpHttpServer.Settings.LOOPBACK_HOSTS, settings.allowedHosts());
    }

    @Test
    public void testSettingsReadTheEnvironmentLists() {
        McpHttpServer.Settings settings = McpHttpServer.Settings.fromEnvironment(Map.of(
                "YANGDB_MCP_HTTP_HOST", "0.0.0.0", "YANGDB_MCP_HTTP_PORT", "9000",
                "YANGDB_MCP_HTTP_ALLOWED_HOSTS", "mcp.example.com, mcp.example.com:443",
                "YANGDB_MCP_HTTP_ALLOWED_ORIGINS", "https://app.example.com"));
        Assert.assertEquals(9000, settings.port());
        Assert.assertEquals(List.of("mcp.example.com", "mcp.example.com:443"), settings.allowedHosts());
        Assert.assertEquals(List.of("https://app.example.com"), settings.allowedOrigins());
    }

    @Test
    public void testUnsafeOrUnknownSettingsAreRefusedAtStartup() {
        try {
            McpHttpServer.Settings.fromEnvironment(Map.of("YANGDB_MCP_HTTP_HOST", "0.0.0.0", "YANGDB_MCP_HTTP_AUTH", "none"));
            Assert.fail("auth none on all interfaces must not start");
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("loopback"));
        }
        try {
            McpHttpServer.Settings.fromEnvironment(Map.of("YANGDB_MCP_HTTP_HOST", "0.0.0.0"));
            Assert.fail("all interfaces without allowed hosts would refuse every remote request");
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("YANGDB_MCP_HTTP_ALLOWED_HOSTS"));
        }
        try {
            McpHttpServer.Settings.fromEnvironment(Map.of("YANGDB_MCP_HTTP_AUTH", "off"));
            Assert.fail("an unknown auth value must not start");
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("engine or none"));
        }
    }
}
