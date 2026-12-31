package com.yangdb.fuse.services.appRegistrars;

/*-
 * #%L
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.executor.materialized.MaterializedEntities;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import com.yangdb.fuse.services.suppliers.RequestIdSupplier;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** F51.3: the four calls on a materialized entity, and what they answer when the engine or OpenSearch refuses */
public class MaterializedRoutesTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    private static final String SHIFT = "/fuse/catalog/indexProvider/Shifts/materialized/Shift";
    private static final List<String> CALLS = new CopyOnWriteArrayList<>();
    private static Jooby app;
    private static int port;
    private static volatile boolean enabled;
    private static volatile FuseError error;

    private static MaterializedStatus called(String call, String status) {
        CALLS.add(call);
        if (error != null) {
            throw new FuseError.FuseErrorException(error);
        }
        return new MaterializedStatus("Shift", "shifts", status, null, null);
    }

    private static final MaterializedEntities ENTITIES = new MaterializedEntities(null, null, null, true) {
        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public MaterializedStatus build(String ontology, String entity) {
            return called("build " + ontology + " " + entity, "running");
        }

        @Override
        public MaterializedStatus refresh(String ontology, String entity) {
            return called("refresh " + ontology + " " + entity, "running");
        }

        @Override
        public MaterializedStatus status(String ontology, String entity) {
            return called("status " + ontology + " " + entity, "finished");
        }

        @Override
        public MaterializedStatus drop(String ontology, String entity, boolean force) {
            return called("drop " + ontology + " " + entity + " " + force, "none");
        }
    };

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(
                        Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, URLS);
        app.use((env, conf, binder) -> {
            binder.bind(MaterializedEntities.class).toInstance(ENTITIES);
            binder.bind(RequestIdSupplier.class).toInstance(() -> "test");
            binder.bind(RequestExternalMetadataSupplier.class).toInstance(() -> null);
        });
        new CatalogControllerRegistrar().register(app, URLS);
        app.start("server.join=false");
        for (int i = 0; i < 100 && !isUp(); i++) {
            Thread.sleep(50);
        }
    }

    private static boolean isUp() {
        try (java.net.Socket ignored = new java.net.Socket("127.0.0.1", port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @AfterClass
    public static void stop() {
        app.stop();
    }

    @Before
    public void reset() {
        CALLS.clear();
        enabled = true;
        error = null;
    }

    /** the body of an answer with this status */
    private static JsonNode call(int status, String method, String at) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + at).openConnection();
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        Assert.assertEquals(method + " " + at, status, connection.getResponseCode());
        try (InputStream in = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
            return new ObjectMapper().readTree(in);
        }
    }

    @Test
    public void testEachCallAnswersTheEntitysStatus() throws Exception {
        JsonNode built = call(202, "POST", SHIFT).path("data");
        Assert.assertEquals("{\"entity\":\"Shift\",\"index\":\"shifts\",\"status\":\"running\"}", built.toString());
        Assert.assertEquals("running", call(202, "POST", SHIFT + "/refresh").at("/data/status").asText());
        Assert.assertEquals("finished", call(200, "GET", SHIFT).at("/data/status").asText());
        Assert.assertEquals("none", call(200, "DELETE", SHIFT).at("/data/status").asText());
        call(200, "DELETE", SHIFT + "?force=true");
        Assert.assertEquals(List.of("build Shifts Shift", "refresh Shifts Shift", "status Shifts Shift", "drop Shifts Shift false",
                "drop Shifts Shift true"), CALLS);
    }

    @Test
    public void testEveryCallIsRefusedWhenTheFeatureIsOff() throws Exception {
        enabled = false;
        for (String[] each : new String[][]{{"POST", SHIFT}, {"POST", SHIFT + "/refresh"}, {"GET", SHIFT}, {"DELETE", SHIFT}}) {
            String why = call(403, each[0], each[1]).path("errorDescription").asText();
            Assert.assertTrue(why, why.contains(MaterializedEntities.ENABLED));
        }
        Assert.assertTrue(CALLS.isEmpty());
    }

    @Test
    public void testAnErrorKeepsItsKind() throws Exception {
        FuseError[] errors = {new FuseError.Refusal("t", "why"), new FuseError.NotFound("t", "why"), new FuseError.Conflict("t", "why"), new FuseError("t", "why")};
        int[] statuses = {400, 404, 409, 500};
        for (int i = 0; i < errors.length; i++) {
            error = errors[i];
            Assert.assertEquals("why", call(statuses[i], "POST", SHIFT).path("errorDescription").asText());
        }
    }
}
