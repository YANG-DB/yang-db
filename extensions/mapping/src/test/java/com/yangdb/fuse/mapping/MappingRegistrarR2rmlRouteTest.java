package com.yangdb.fuse.mapping;

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.mapping.service.MappingRegistrar;
import com.yangdb.fuse.services.appRegistrars.LoggingJacksonRendererRegistrar;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.transport.client.Client;

import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/** F48: a mapping that is refused is the caller's error, over HTTP. The import itself: R2rmlImporterTest, docker/e2e. */
public class MappingRegistrarR2rmlRouteTest {
    private static Jooby app;
    private static int port;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        // a refusal comes before any index is read
        Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class[]{Client.class}, (proxy, method, args) -> {
            if (method.getName().equals("hashCode")) return 1;
            if (method.getName().equals("toString")) return "no cluster";
            throw new UnsupportedOperationException(method.getName());
        });
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty().withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, new DefaultAppUrlSupplier("/fuse"));
        app.use((env, conf, binder) -> binder.bind(Client.class).toInstance(client));
        new MappingRegistrar().register(app, new DefaultAppUrlSupplier("/fuse"));
        app.start("server.join=false");
    }

    @AfterClass
    public static void stop() {
        app.stop();
    }

    private static String refused(Map<String, Object> body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + "/fuse/mapping/r2rml").openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Accept", "application/json");
        connection.setDoOutput(true);
        try (OutputStream out = connection.getOutputStream()) {
            out.write(new ObjectMapper().writeValueAsBytes(body));
        }
        Assert.assertEquals(400, connection.getResponseCode());
        return new String(connection.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    public void testAnUnsupportedConstructIsABadRequestThatNamesIt() throws Exception {
        String answer = refused(Map.of("ontology", "Hr", "mapping", "@prefix rr: <http://www.w3.org/ns/r2rml#> ."
                + " <#A> rr:logicalTable [ rr:sqlQuery \"SELECT 1\" ] ."));
        Assert.assertTrue(answer, answer.contains("R2RML import refused") && answer.contains("rr:sqlQuery is not supported"));
    }

    @Test
    public void testARequestWithoutAMappingIsABadRequest() throws Exception {
        String answer = refused(Map.of("ontology", "Hr"));
        Assert.assertTrue(answer, answer.contains("mapping"));
    }
}
