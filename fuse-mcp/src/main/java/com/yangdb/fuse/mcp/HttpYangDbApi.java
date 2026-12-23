package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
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

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

/** {@link YangDbApi} over HTTP, with an optional Authorization header (an API key or basic auth). */
public class HttpYangDbApi implements YangDbApi {
    private final String baseUrl;
    private final String authorization;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Duration timeout;

    /**
     * @param baseUrl       the service, e.g. {@code http://localhost:8888}
     * @param authorization the whole Authorization header value, or null for none
     */
    public HttpYangDbApi(String baseUrl, String authorization, Duration timeout) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.authorization = authorization;
        this.timeout = timeout;
    }

    /** the Authorization value for an API key ({@code ApiKey ydb_...}) or, failing that, a user and password */
    public static String authorization(String apiKey, String user, String password) {
        if (apiKey != null && !apiKey.isEmpty()) {
            return "ApiKey " + apiKey;
        }
        if (user != null && !user.isEmpty()) {
            return "Basic " + Base64.getEncoder().encodeToString((user + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
        }
        return null;
    }

    @Override
    public String get(String path, Map<String, String> params) throws IOException {
        String query = params.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return send(builder(path + (query.isEmpty() ? "" : "?" + query)).GET().build());
    }

    @Override
    public String post(String path, String jsonBody) throws IOException {
        return send(builder(path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build());
    }

    @Override
    public String delete(String path) throws IOException {
        return send(builder(path).DELETE().build());
    }

    /**
     * {@code GET /fuse/auth/whoami} as another caller: with that caller's Authorization value instead of this client's.
     * The streamable HTTP transport checks a remote client's credential with it ({@link McpHttpGate}).
     */
    public String whoami(String callerAuthorization) throws IOException {
        return send(builder("/fuse/auth/whoami", callerAuthorization).GET().build());
    }

    private HttpRequest.Builder builder(String pathAndQuery) {
        return builder(pathAndQuery, authorization);
    }

    private HttpRequest.Builder builder(String pathAndQuery, String authorization) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + pathAndQuery))
                .timeout(timeout).header("Accept", "application/json");
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return builder;
    }

    private String send(HttpRequest request) throws IOException {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new YangDbApiException(response.statusCode(), response.body());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
