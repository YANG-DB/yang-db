package com.yangdb.fuse.services.appRegistrars;

import com.codahale.metrics.MetricRegistry;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest.GraphFormat;
import com.yangdb.fuse.services.controllers.PageController;
import com.yangdb.fuse.services.controllers.StandardPageController;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** F48: {@code GET .../page/{id}/format/{format}/data} over HTTP, with the real page controller and a stand-in driver */
public class PageFormatRoutesTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    private static final String TRIPLE = "<http://yangdb.org/Person/p1> <http://yangdb.org/name> \"Ann\" .\n";
    private static Jooby app;
    private static int port;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        PageDriver driver = mock(PageDriver.class);
        when(driver.format(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(driver.format("q", "1", "2", GraphFormat.NTRIPLES)).thenReturn(Optional.of(TRIPLE));
        when(driver.format("q", "1", "2", GraphFormat.XML)).thenReturn(Optional.of("<graphml/>"));
        when(driver.format(eq("refused"), any(), any(), any())).thenThrow(
                new FuseError.FuseErrorException("no type", new FuseError.Refusal("RDF export", "no type")));
        PageController controller = new StandardPageController(driver);
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(
                        Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, URLS);
        app.use((env, conf, binder) -> binder.bind(PageController.class).toInstance(controller));
        new PageControllerRegistrar().register(app, URLS);
        app.start("server.join=false");
    }

    @AfterClass
    public static void stop() {
        app.stop();
    }

    @Test
    public void testNTriplesAreAnsweredAsTheirOwnMediaType() throws Exception {
        HttpURLConnection reply = get("q", "NTRIPLES");
        Assert.assertEquals(200, reply.getResponseCode());
        Assert.assertTrue(reply.getContentType(), reply.getContentType().startsWith("application/n-triples"));
        Assert.assertEquals(TRIPLE, body(reply.getInputStream()));
    }

    @Test
    public void testAPageThatIsNotThereIsNotAnEmptyGraph() throws Exception {
        Assert.assertEquals(404, get("none", "NTRIPLES").getResponseCode());
    }

    @Test
    public void testAGraphTheFormatCantExpressIsABadRequest() throws Exception {
        HttpURLConnection reply = get("refused", "NTRIPLES");
        Assert.assertEquals(400, reply.getResponseCode());
        Assert.assertTrue(body(reply.getErrorStream()).contains("no type"));
    }

    @Test
    public void testGraphMlIsStillAnsweredAsXml() throws Exception {
        HttpURLConnection reply = get("q", "XML");
        Assert.assertEquals(200, reply.getResponseCode());
        Assert.assertTrue(reply.getContentType(), reply.getContentType().contains("xml"));
        Assert.assertEquals("<graphml/>", body(reply.getInputStream()));
    }

    private static HttpURLConnection get(String query, String format) throws IOException {
        return (HttpURLConnection) new URL("http://localhost:" + port + "/fuse/query/" + query + "/cursor/1/page/2/format/" + format + "/data")
                .openConnection();
    }

    private static String body(InputStream in) throws IOException {
        try (InputStream stream = in) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
