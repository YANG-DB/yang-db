package com.yangdb.fuse.client;

/*-
 * #%L
 * fuse-core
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

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

/**
 * The HTTP calls of {@link FuseClient}, on the JDK's {@link HttpClient}.
 *
 * <p>It replaces rest-assured, which pulled Groovy into the engine jar, and keeps its behaviour: a non-String body
 * is written as JSON by a default Jackson mapper with the modules on the classpath, the response body is returned
 * whatever the status, and the Content-Type is sent on every request, GETs included.
 */
final class FuseHttp {
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private FuseHttp() {}

    static String get(String url, String contentType) {
        return send(request(url, contentType).GET().build());
    }

    static String post(String url, Object body) {
        final String json;
        try {
            json = body instanceof String ? (String) body : MAPPER.writeValueAsString(body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return send(request(url, "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build());
    }

    static String delete(String url, String contentType) {
        return send(request(url, contentType).DELETE().build());
    }

    /** A multipart/form-data POST with a text field and a file under the same field name. */
    static String postFile(String url, String field, String fieldValue, File file) {
        final String boundary = "----FuseHttp" + UUID.randomUUID().toString().replace("-", "");
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            write(out, "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + field + "\"\r\n"
                    + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                    + fieldValue + "\r\n");
            write(out, "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + file.getName() + "\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n");
            out.write(Files.readAllBytes(file.toPath()));
            write(out, "\r\n--" + boundary + "--\r\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return send(request(url, "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build());
    }

    private static HttpRequest.Builder request(String url, String contentType) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", contentType)
                .header("Accept", "*/*");
    }

    private static String send(HttpRequest request) {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while calling " + request.uri(), e);
        }
    }

    private static void write(ByteArrayOutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }
}
