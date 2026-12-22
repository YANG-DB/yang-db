package com.yangdb.fuse.services.appRegistrars;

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

import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.BuildVersion;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;

public class HealthAppRegistrarTest {
    private static Jooby app;
    private static int port;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        new HealthAppRegistrar().register(app, new DefaultAppUrlSupplier("/fuse"));
        app.start("server.join=false");
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                if (call("/fuse/health")[0].equals("200")) {
                    return;
                }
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

    /** @return status and body */
    private static String[] call(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        int status = connection.getResponseCode();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
            return new String[]{String.valueOf(status), in.readLine()};
        } finally {
            connection.disconnect();
        }
    }

    @Test
    public void testHealthAnswersAlive() throws IOException {
        String[] answer = call("/fuse/health");
        Assert.assertEquals("200", answer[0]);
        Assert.assertEquals("Alive And Well...", answer[1]);
    }

    /** the engine's yangdb-version.properties is filtered with the project version */
    @Test
    public void testBuildVersionIsTheFilteredProjectVersion() {
        String version = BuildVersion.get();
        Assert.assertFalse(version.contains("${"));
        Assert.assertNotEquals(BuildVersion.UNKNOWN, version);
        Assert.assertTrue(version, version.matches("\\d+\\.\\d+\\.\\d+.*"));
    }

    @Test
    public void testVersionAnswersTheBuildVersion() throws IOException {
        String[] answer = call("/fuse/version");
        Assert.assertEquals("200", answer[0]);
        Assert.assertEquals(BuildVersion.get(), answer[1]);
        Assert.assertNotEquals("unknown", answer[1]);
    }
}
