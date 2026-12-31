package com.yangdb.fuse.opensearch.client;

/*-
 * #%L
 * fuse-opensearch-client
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

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** a REST call the RHLC has no request class for: its answer is what OpenSearch said, errors included */
public class RestCallActionTest {
    private HttpServer server;
    private Client client;

    /** answers the request itself, with the status the path names */
    @Before
    public void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String asked = exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = asked.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(Integer.parseInt(exchange.getRequestURI().getPath().substring(1)), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY);
    }

    @After
    public void stopStub() {
        client.close();
        server.stop(0);
    }

    private RestCallAction.Answer call(String method, String endpoint, String json) {
        return client.execute(RestCallAction.INSTANCE, new RestCallAction.Call(method, endpoint, json)).actionGet();
    }

    @Test
    public void testACallSendsItsMethodPathQueryAndBody() {
        RestCallAction.Answer answer = call("PUT", "/200?force=true", "{\"a\":\"\u00e9\"}");
        assertEquals(200, answer.getStatus());
        assertEquals("PUT /200?force=true {\"a\":\"\u00e9\"}", answer.getBody());
        assertEquals("GET /200 ", call("GET", "/200", null).getBody());
    }

    @Test
    public void testAnErrorStatusIsAnAnswer() {
        for (int status : new int[]{400, 403, 404, 409, 500}) {
            RestCallAction.Answer answer = call("DELETE", "/" + status, null);
            assertEquals(status, answer.getStatus());
            assertEquals("DELETE /" + status + " ", answer.getBody());
        }
    }

    @Test
    public void testAServerThatIsGoneIsAFailure() {
        server.stop(0);
        try {
            call("GET", "/200", null);
        } catch (Exception e) {
            return;
        }
        fail("expected a failure");
    }
}
