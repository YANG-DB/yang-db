package com.yangdb.fuse.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The requests {@link FuseHttp} sends, as the engine receives them. */
public class FuseHttpTest {
    private static HttpServer server;
    private static String base;
    private static final AtomicReference<String[]> last = new AtomicReference<>();
    private static volatile int status = 200;

    @BeforeClass
    public static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            last.set(new String[]{ex.getRequestMethod(), ex.getRequestURI().toString(),
                    ex.getRequestHeaders().getFirst("Content-Type"), body});
            byte[] out = ("{\"echo\":\"" + ex.getRequestMethod() + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterClass
    public static void stop() {
        server.stop(0);
    }

    @Before
    public void reset() {
        status = 200;
    }

    @Test
    public void getSendsContentTypeAndReturnsBody() {
        assertEquals("{\"echo\":\"GET\"}", FuseHttp.get(base + "/fuse?x=1", "application/json"));
        assertEquals("GET", last.get()[0]);
        assertEquals("/fuse?x=1", last.get()[1]);
        assertEquals("application/json", last.get()[2]);
    }

    @Test
    public void postWritesObjectsAsJsonAndStringsAsIs() {
        Map<String, Object> body = Collections.singletonMap("name", "Dragons ü");
        FuseHttp.post(base + "/q", body);
        assertEquals("POST", last.get()[0]);
        assertTrue(last.get()[2].startsWith("application/json"));
        assertEquals("{\"name\":\"Dragons ü\"}", last.get()[3]);

        FuseHttp.post(base + "/q", "{\"raw\":true}");
        assertEquals("{\"raw\":true}", last.get()[3]);
    }

    @Test
    public void errorStatusStillReturnsBody() {
        status = 500;
        assertEquals("{\"echo\":\"DELETE\"}", FuseHttp.delete(base + "/q/1", "application/json"));
        assertEquals("DELETE", last.get()[0]);
    }

    @Test
    public void postFileSendsMultipartWithFieldAndFile() throws Exception {
        File f = File.createTempFile("fuse-http", ".csv");
        f.deleteOnExit();
        Files.write(f.toPath(), "id,name\n1,a\n".getBytes(StandardCharsets.UTF_8));

        FuseHttp.postFile(base + "/load", "file", f.toURI().toASCIIString(), f);
        String[] r = last.get();
        assertTrue(r[2].startsWith("multipart/form-data; boundary="));
        String boundary = r[2].substring(r[2].indexOf('=') + 1);
        assertTrue(r[3].contains("Content-Disposition: form-data; name=\"file\"\r\n"));
        assertTrue(r[3].contains(f.toURI().toASCIIString()));
        assertTrue(r[3].contains("name=\"file\"; filename=\"" + f.getName() + "\""));
        assertTrue(r[3].contains("id,name\n1,a\n"));
        assertTrue(r[3].endsWith("--" + boundary + "--\r\n"));
    }
}
