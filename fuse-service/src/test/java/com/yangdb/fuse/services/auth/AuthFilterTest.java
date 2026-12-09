package com.yangdb.fuse.services.auth;


/*-
 * #%L
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.resource.store.ResourceOwner;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.services.appRegistrars.AuthAppRegistrar;
import com.yangdb.fuse.services.appRegistrars.BeforeAfterAppRegistrar;
import com.yangdb.fuse.services.appRegistrars.CorsAppRegistrar;
import com.yangdb.fuse.services.appRegistrars.HealthAppRegistrar;
import org.jooby.Jooby;
import org.jooby.RequestLogger;
import org.jooby.json.Jackson;
import org.jooby.metrics.Metrics;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.slf4j.MDC;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The authentication filter in a Jooby app laid out like FuseApp: the request logger, then the filter, then a module
 * that adds routes at start (Metrics: /sys/*), the engine's registrars and some routes.
 * Answers the F1 note's "not verified" items: a filter declared first guards module routes; the extended request log
 * writes no Authorization header; ${?VAR} is resolved on Jooby's config path.
 */
public class AuthFilterTest {
    private static final String HASH =
            "pbkdf2-sha256$1000$AAECAwQFBgcICQoLDA0ODw==$yRTMTwbMbo9G0VfjobWqerzuuxe7BETNTErBbKKumGQ=";
    private static final String ADMIN = basic("admin", "correct horse");
    private static final String READER = basic("reader", "correct horse");
    private static final List<String> ACCESS_LOG = new CopyOnWriteArrayList<>();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final InMemoryApiKeyStore STORE = new InMemoryApiKeyStore();
    private static final AuthFilter AUTH = new AuthFilter();
    private static Jooby app;
    private static int port;

    private static AuthSettings settings(boolean enabled) {
        return new AuthSettings(enabled, Arrays.asList(
                new AuthSettings.User("admin", Role.ADMIN, HASH),
                new AuthSettings.User("reader", Role.READ, HASH)),
                AuthSettings.DEFAULT_OPEN_PATHS, true, 60);
    }

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.parseString("fuse.auth.enabled = true\n" +
                "fuse.cors.origins = [ \"https://app.example\" ]\n" +
                "f1a.fromEnv = ${?HOME}\n"));
        DefaultAppUrlSupplier urls = new DefaultAppUrlSupplier("/fuse");
        app.use("*", new RequestLogger(AuthFilter::accessLogUser).extended().log(ACCESS_LOG::add));
        app.use("*", "*", AUTH);
        app.use(new Metrics(new MetricRegistry()).threadDump().ping());
        app.use(new Jackson());
        new BeforeAfterAppRegistrar().register(app, urls);
        new CorsAppRegistrar().register(app, urls);
        new HealthAppRegistrar().register(app, urls);
        new AuthAppRegistrar(AUTH).register(app, urls);
        app.get("/swagger", () -> "swagger");
        app.get("/fuse/metrics", () -> "metrics");
        app.get("/fuse/query", () -> "owner=" + MDC.get(ResourceOwner.MDC_KEY));
        app.get("/fuse/internal/config", () -> "config");
        app.get("/fuse/internal/env", req -> req.require(Config.class).getString("f1a.fromEnv"));
        AUTH.start(new Authenticator(settings(true), () -> STORE));
        app.start("server.join=false");
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                if (call("GET", "/fuse/health", null).code == 200) return;
            } catch (IOException notReadyYet) {
                if (System.currentTimeMillis() > deadline)
                    throw new IllegalStateException("test server did not start on port " + port, notReadyYet);
                Thread.sleep(100);
            }
        }
    }

    @AfterClass
    public static void stop() {
        if (app != null) app.stop();
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static final class Answer {
        int code;
        String body;
        HttpURLConnection connection;
    }

    private static Answer call(String method, String path, String authorization) throws IOException {
        return call(method, path, authorization, null);
    }

    private static Answer call(String method, String path, String authorization, String json) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Origin", "https://app.example");
        if (authorization != null) connection.setRequestProperty("Authorization", authorization);
        if (json != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
        Answer answer = new Answer();
        answer.connection = connection;
        answer.code = connection.getResponseCode();
        InputStream in = answer.code < 400 ? connection.getInputStream() : connection.getErrorStream();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            in.close();
        }
        answer.body = bytes.toString("UTF-8");
        return answer;
    }

    @Test
    public void testNoCredentialsIs401WithAChallengeAndAJsonError() throws Exception {
        Answer answer = call("GET", "/fuse/query", null);
        Assert.assertEquals(401, answer.code);
        Assert.assertEquals(AuthFilter.REALM, answer.connection.getHeaderField("WWW-Authenticate"));
        Assert.assertEquals("Unauthorized", MAPPER.readTree(answer.body).get("errorCode").asText());
    }

    @Test
    public void testWrongCredentialsAre401() throws Exception {
        Assert.assertEquals(401, call("GET", "/fuse/query", basic("admin", "wrong")).code);
        Assert.assertEquals(401, call("GET", "/fuse/query", "ApiKey ydb_0123_nope").code);
        Assert.assertEquals(401, call("GET", "/fuse/query", "Bearer something").code);
    }

    @Test
    public void testHealthAndPagesAreOpenAndMetricsIsNot() throws Exception {
        Assert.assertEquals(200, call("GET", "/fuse/health", null).code);
        Assert.assertEquals(200, call("GET", "/swagger", null).code);
        Assert.assertEquals(401, call("GET", "/fuse/metrics", null).code);
        Assert.assertEquals(200, call("GET", "/fuse/metrics", READER).code);
    }

    @Test
    public void testAReaderQueriesAndTheRouteSeesTheCallerAsOwner() throws Exception {
        Answer answer = call("GET", "/fuse/query", READER);
        Assert.assertEquals(200, answer.code);
        Assert.assertEquals("owner=reader", MAPPER.readTree(answer.body).asText());
    }

    @Test
    public void testAReaderOnAnAdminRouteIs403() throws Exception {
        Assert.assertEquals(403, call("GET", "/fuse/internal/config", READER).code);
        Assert.assertEquals(200, call("GET", "/fuse/internal/config", ADMIN).code);
        Assert.assertEquals("an unnamed route needs admin", 403, call("GET", "/fuse/not/a/route", READER).code);
        Assert.assertEquals(404, call("GET", "/fuse/not/a/route", ADMIN).code);
    }

    /**
     * "Not verified" in the F1 note: the Metrics module adds /sys/* at start, after the filter was declared
     */
    @Test
    public void testModuleRoutesAreGuardedByAFilterDeclaredFirst() throws Exception {
        Assert.assertEquals(401, call("GET", "/sys/thread-dump", null).code);
        Assert.assertEquals(401, call("GET", "/sys/ping", null).code);
        Assert.assertEquals(403, call("GET", "/sys/thread-dump", READER).code);
        Assert.assertEquals(200, call("GET", "/sys/thread-dump", ADMIN).code);
    }

    /**
     * a raw HTTP/1.1 request: HttpURLConnection drops restricted headers such as Origin and Access-Control-Request-*
     *
     * @return the status line, then the headers, lower-cased names
     */
    private static Map<String, String> raw(String method, String path, String... headers) throws IOException {
        try (Socket socket = new Socket("localhost", port)) {
            StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n");
            for (String header : headers) request.append(header).append("\r\n");
            socket.getOutputStream().write(request.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            Map<String, String> answer = new LinkedHashMap<>();
            answer.put("status", reader.readLine());
            for (String line; (line = reader.readLine()) != null && !line.isEmpty(); ) {
                int colon = line.indexOf(':');
                answer.merge(line.substring(0, colon).trim().toLowerCase(), line.substring(colon + 1).trim(), (a, b) -> a + ", " + b);
            }
            return answer;
        }
    }

    @Test
    public void testAPreflightNeedsNoCredentialsAndAllowsTheAuthorizationHeader() throws Exception {
        Map<String, String> answer = raw("OPTIONS", "/fuse/query", "Origin: https://app.example",
                "Access-Control-Request-Method: DELETE", "Access-Control-Request-Headers: authorization, content-type");
        Assert.assertTrue(answer.toString(), answer.get("status").contains(" 200"));
        Assert.assertTrue(answer.toString(), answer.getOrDefault("access-control-allow-headers", "").contains("authorization"));
        Assert.assertTrue(answer.toString(), answer.getOrDefault("access-control-allow-methods", "").contains("DELETE"));
        Assert.assertEquals(answer.toString(), "https://app.example", answer.get("access-control-allow-origin"));
    }

    @Test
    public void testWithAuthOnOnlyListedOriginsGetTheCorsHeader() throws Exception {
        Map<String, String> listed = raw("GET", "/fuse/health", "Origin: https://app.example");
        Assert.assertEquals(listed.toString(), "https://app.example", listed.get("access-control-allow-origin"));
        Assert.assertEquals(listed.toString(), "Origin", listed.get("vary"));
        Map<String, String> other = raw("GET", "/fuse/health", "Origin: https://evil.example");
        Assert.assertTrue(other.toString(), other.get("status").contains(" 200"));
        Assert.assertNull(other.toString(), other.get("access-control-allow-origin"));
        Map<String, String> preflight = raw("OPTIONS", "/fuse/query", "Origin: https://evil.example",
                "Access-Control-Request-Method: GET", "Access-Control-Request-Headers: authorization");
        Assert.assertNull(preflight.toString(), preflight.get("access-control-allow-origin"));
    }

    @Test
    public void testApiKeyLifecycle() throws Exception {
        Answer created = call("POST", "/fuse/auth/keys", ADMIN, "{\"name\":\"etl\",\"role\":\"read\",\"expires\":\"2099-06-30\"}");
        Assert.assertEquals(created.body, 201, created.code);
        JsonNode body = MAPPER.readTree(created.body);
        String key = body.get("key").asText();
        String id = body.get("id").asText();
        Assert.assertTrue(key.startsWith("ydb_" + id + "_"));
        Assert.assertFalse("only the hash is stored", STORE.keys.get(id).getSecretHash().contains(key.substring(key.lastIndexOf('_'))));
        Assert.assertEquals("admin", STORE.keys.get(id).getCreatedBy());

        Answer whoami = call("GET", "/fuse/auth/whoami", "ApiKey " + key);
        Assert.assertEquals(200, whoami.code);
        Assert.assertEquals("etl", MAPPER.readTree(whoami.body).get("name").asText());
        Assert.assertEquals("read", MAPPER.readTree(whoami.body).get("role").asText());
        Assert.assertEquals(200, call("GET", "/fuse/query", "ApiKey " + key).code);
        Assert.assertEquals("a read key can't manage keys", 403, call("GET", "/fuse/auth/keys", "ApiKey " + key).code);

        Answer list = call("GET", "/fuse/auth/keys", ADMIN);
        Assert.assertEquals(200, list.code);
        Assert.assertTrue(list.body.contains(id));
        Assert.assertFalse("no hashes in the listing", list.body.contains("secretHash"));
        Assert.assertFalse(list.body.contains(STORE.keys.get(id).getSecretHash()));

        Assert.assertEquals(200, call("DELETE", "/fuse/auth/keys/" + id, ADMIN).code);
        Assert.assertEquals("revoked", 401, call("GET", "/fuse/query", "ApiKey " + key).code);
        Assert.assertNotNull("the document stays, for audit", STORE.keys.get(id).getRevoked());
        Assert.assertEquals(404, call("DELETE", "/fuse/auth/keys/0000", ADMIN).code);
    }

    @Test
    public void testKeyCreationChecksItsInput() throws Exception {
        Assert.assertEquals(400, call("POST", "/fuse/auth/keys", ADMIN, "{\"role\":\"read\"}").code);
        Assert.assertEquals(400, call("POST", "/fuse/auth/keys", ADMIN, "{\"name\":\"x\",\"role\":\"owner\"}").code);
        Assert.assertEquals(400, call("POST", "/fuse/auth/keys", ADMIN, "{\"name\":\"x\",\"expires\":\"soon\"}").code);
        Assert.assertEquals(400, call("POST", "/fuse/auth/keys", ADMIN, "not json").code);
    }

    /**
     * "Not verified" in the F1 note: the extended request log writes no Authorization header (nor any secret)
     */
    @Test
    public void testTheRequestLogHasTheCallerButNoCredentials() throws Exception {
        ACCESS_LOG.clear();
        call("GET", "/fuse/query", READER);
        call("GET", "/fuse/query", basic("admin", "a-wrong-password"));
        call("GET", "/fuse/query", "ApiKey ydb_0a0b_SECRETVALUE");
        long deadline = System.currentTimeMillis() + 5_000;
        while (ACCESS_LOG.size() < 3 && System.currentTimeMillis() < deadline) Thread.sleep(50);
        String log = String.join("\n", ACCESS_LOG);
        Assert.assertEquals(log, 3, ACCESS_LOG.size());
        Assert.assertTrue("the reader is the log line's user: " + log, ACCESS_LOG.get(0).contains(" reader "));
        for (String secret : new String[]{"correct horse", READER.substring(6), "a-wrong-password", "SECRETVALUE", "Authorization", "Basic", "ApiKey"})
            Assert.assertFalse(secret + " in " + log, log.contains(secret));
        Assert.assertTrue("refused requests are logged too: " + log, log.contains(" 401 "));
    }

    /**
     * "Not verified" in the F1 note: ${?VAR} in the config handed to Jooby is resolved from the environment
     */
    @Test
    public void testEnvironmentSubstitutionOnJoobysConfigPath() throws Exception {
        Assert.assertEquals(System.getenv("HOME"), MAPPER.readTree(call("GET", "/fuse/internal/env", ADMIN).body).asText());
    }

    @Test
    public void testWithAuthOffEveryRouteIsOpenAsBefore() throws Exception {
        AUTH.start(new Authenticator(settings(false), () -> STORE));
        try {
            Assert.assertEquals(200, call("GET", "/fuse/internal/config", null).code);
            Assert.assertEquals(200, call("GET", "/sys/thread-dump", null).code);
            Answer query = call("GET", "/fuse/query", null);
            Assert.assertEquals("owner=null", MAPPER.readTree(query.body).asText());
            Assert.assertEquals("anonymous", MAPPER.readTree(call("GET", "/fuse/auth/whoami", null).body).get("name").asText());
        } finally {
            AUTH.start(new Authenticator(settings(true), () -> STORE));
        }
    }
}
