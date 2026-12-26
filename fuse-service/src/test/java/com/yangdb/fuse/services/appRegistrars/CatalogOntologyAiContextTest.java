package com.yangdb.fuse.services.appRegistrars;

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.ontology.DirectoryOntologyProvider;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.ontology.AiContext;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.ExternalMetadata;
import com.yangdb.fuse.services.controllers.CatalogController;
import com.yangdb.fuse.services.controllers.StandardCatalogController;
import com.yangdb.fuse.services.controllers.logging.LoggingCatalogController;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import com.yangdb.fuse.services.suppliers.RequestIdSupplier;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

import static com.yangdb.fuse.model.transport.Status.NOT_FOUND;
import static com.yangdb.fuse.model.transport.Status.OK;

/**
 * F46: the catalog routes return an ontology's aiContext, and leave the field out where there is none.
 * KNOWN_ISSUES Q92: POST refuses an ontology whose name can't be a file name with 400, through the logging controller.
 */
public class CatalogOntologyAiContextTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    @ClassRule
    public static final TemporaryFolder FOLDER = new TemporaryFolder(new File("target"));
    private static Jooby app;
    private static int port;

    private static Ontology ontology() {
        EntityType dragon = new EntityType("Dragon", "Dragon", Collections.singletonList("name"));
        AiContext ai = new AiContext();
        ai.setDescription("A dragon");
        ai.setSynonyms(Arrays.asList("wyrm", "drake"));
        ai.setInstructions("Match on name");
        ai.setExampleQuestions(Collections.singletonList("Which dragons are red?"));
        dragon.setAiContext(ai);
        EntityType plain = new EntityType("Person", "Person", Collections.singletonList("name"));
        Ontology ontology = new Ontology();
        ontology.setOnt("Dragons");
        ontology.getEntityTypes().addAll(Arrays.asList(dragon, plain));
        return ontology;
    }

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
        CatalogController catalog = new LoggingCatalogController(new StandardCatalogController(
                new DirectoryOntologyProvider("target/" + FOLDER.getRoot().getName()), null),
                LoggerFactory.getLogger(CatalogOntologyAiContextTest.class), () -> "test", () -> new ExternalMetadata("test", "test"), new MetricRegistry());
        CatalogController controller = (CatalogController) Proxy.newProxyInstance(CatalogController.class.getClassLoader(),
                new Class<?>[]{CatalogController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getOntology")) {
                        return ContentResponse.Builder.builder(OK, NOT_FOUND).data(ontology()).compose();
                    }
                    if (method.getName().equals("getOntologies")) {
                        return ContentResponse.Builder.builder(OK, NOT_FOUND).data(Collections.singletonList(ontology())).compose();
                    }
                    if (method.getName().equals("addOntology")) {
                        return catalog.addOntology((Ontology) args[0]);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        app.use((env, conf, binder) -> {
            binder.bind(CatalogController.class).toInstance(controller);
            binder.bind(RequestIdSupplier.class).toInstance(() -> "test");
            binder.bind(RequestExternalMetadataSupplier.class).toInstance(() -> null);
        });
        new CatalogControllerRegistrar().register(app, URLS);
        app.start("server.join=false");
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                get("/fuse/catalog/ontology/Dragons");
                return;
            } catch (IOException notReadyYet) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IllegalStateException("test server did not start on port " + port, notReadyYet);
                }
                Thread.sleep(100);
            }
        }
    }

    @AfterClass
    public static void stop() {
        if (app != null) {
            app.stop();
        }
    }

    private static String get(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestProperty("Accept", "application/json");
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    /** the status, then the body */
    private static String post(String ontology) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + "/fuse/catalog/ontology").openConnection();
        connection.setDoOutput(true);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = connection.getOutputStream()) {
            out.write(ontology.getBytes(StandardCharsets.UTF_8));
        }
        int status = connection.getResponseCode();
        try (InputStream in = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
            return status + " " + new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    @Test
    public void testPostOntologyWritesItsFile() throws Exception {
        String answer = post("{\"ont\":\"Flights\"}");
        Assert.assertTrue(answer, answer.startsWith("200 "));
        Assert.assertTrue(new File(FOLDER.getRoot(), "Flights.json").isFile());
    }

    @Test
    public void testPostOntologyWithANameThatIsNotAFileNameIsABadRequest() throws Exception {
        for (String name : new String[]{"\"../x\"", "\"a/b\"", "\"a\\\\b\"", "\".x\"", "\"\"", "null"}) {
            String answer = post("{\"ont\":" + name + "}");
            Assert.assertTrue(name + ": " + answer, answer.startsWith("400 "));
            Assert.assertTrue(name + ": " + answer, answer.contains("the ontology must have a name"));
        }
        Assert.assertFalse(new File(FOLDER.getRoot().getParentFile(), "x.json").exists());
    }

    /** a file that can't be written is the engine's error: a directory that is not empty is in its place */
    @Test
    public void testPostOntologyThatCantBeWrittenIsAnInternalError() throws Exception {
        Assert.assertTrue(new File(FOLDER.getRoot(), "Blocked.json/x").mkdirs());
        String answer = post("{\"ont\":\"Blocked\"}");
        Assert.assertTrue(answer, answer.startsWith("500 ") && answer.contains("[Blocked]"));
    }

    @Test
    public void testGetOntologyReturnsAiContextAndOmitsItWhereAbsent() throws Exception {
        JsonNode types = new ObjectMapper().readTree(get("/fuse/catalog/ontology/Dragons")).path("data").path("entityTypes");
        JsonNode ai = types.get(0).path("aiContext");
        Assert.assertEquals("A dragon", ai.path("description").asText());
        Assert.assertEquals("wyrm", ai.path("synonyms").get(0).asText());
        Assert.assertEquals("Match on name", ai.path("instructions").asText());
        Assert.assertEquals("Which dragons are red?", ai.path("exampleQuestions").get(0).asText());
        Assert.assertFalse(types.get(1).has("aiContext"));
    }

    @Test
    public void testListOntologiesReturnsAiContext() throws Exception {
        JsonNode first = new ObjectMapper().readTree(get("/fuse/catalog/ontology")).path("data").get(0);
        Assert.assertEquals("A dragon", first.path("entityTypes").get(0).path("aiContext").path("description").asText());
    }
}
