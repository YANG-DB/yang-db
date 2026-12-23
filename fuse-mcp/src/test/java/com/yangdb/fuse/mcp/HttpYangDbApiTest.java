package com.yangdb.fuse.mcp;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public class HttpYangDbApiTest {
    private HttpServer server;
    private final AtomicReference<String> seen = new AtomicReference<>();
    private final AtomicReference<String> auth = new AtomicReference<>();
    private volatile int status = 200;

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seen.set(exchange.getRequestMethod() + " " + exchange.getRequestURI()
                    + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private HttpYangDbApi api(String authorization) {
        return new HttpYangDbApi("http://127.0.0.1:" + server.getAddress().getPort() + "/", authorization, Duration.ofSeconds(5));
    }

    @Test
    public void testGetEncodesParametersAndSendsTheAuthorizationHeader() throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cypher", "MATCH (n) WHERE n.a = 'x y' RETURN n");
        Assert.assertEquals("{\"ok\":true}", api("ApiKey ydb_1_2").get("/fuse/query/cypher/run", params));
        Assert.assertEquals("GET /fuse/query/cypher/run?cypher=MATCH+%28n%29+WHERE+n.a+%3D+%27x+y%27+RETURN+n ", seen.get());
        Assert.assertEquals("ApiKey ydb_1_2", auth.get());
    }

    @Test
    public void testPostAndDeleteUseTheirMethods() throws Exception {
        api(null).post("/fuse/query/cypher", "{\"a\":1}");
        Assert.assertEquals("POST /fuse/query/cypher {\"a\":1}", seen.get());
        Assert.assertNull(auth.get());
        api(null).delete("/fuse/query/q1");
        Assert.assertTrue(seen.get().startsWith("DELETE /fuse/query/q1"));
    }

    @Test
    public void testWhoamiSendsTheCallersCredentialNotItsOwn() throws Exception {
        api("ApiKey ydb_server").whoami("ApiKey ydb_caller");
        Assert.assertTrue(seen.get(), seen.get().startsWith("GET /fuse/auth/whoami"));
        Assert.assertEquals("ApiKey ydb_caller", auth.get());
    }

    @Test
    public void testAnErrorStatusBecomesAnException() throws Exception {
        status = 400;
        try {
            api(null).get("/x", new LinkedHashMap<>());
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertEquals(400, e.getStatus());
            Assert.assertTrue(e.getMessage().contains("{\"ok\":true}"));
        }
    }

    @Test
    public void testAuthorizationPrefersAnApiKeyThenBasic() {
        Assert.assertEquals("ApiKey k", HttpYangDbApi.authorization("k", "u", "p"));
        Assert.assertEquals("Basic dTpw", HttpYangDbApi.authorization(null, "u", "p"));
        Assert.assertNull(HttpYangDbApi.authorization("", "", ""));
    }
}
