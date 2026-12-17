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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;
import software.amazon.awssdk.http.auth.spi.signer.SignedRequest;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Embeds text with an Amazon Titan Text Embeddings model on Amazon Bedrock ({@code InvokeModel}).
 * <p>
 * The request is signed with the SDK's SigV4 signer and sent over {@code java.net.http}, as fuse-opensearch-client
 * signs OpenSearch requests: no Bedrock service client, so the jar gains only the SDK's auth modules. Credentials come
 * from the SDK's default chain (environment, the shared profile file, ECS task role, EC2 instance profile) and are
 * never logged, echoed or put in an error. Needs the IAM action {@code bedrock:InvokeModel} on the model.
 * <p>
 * Models: {@code amazon.titan-embed-text-v2:0} (256, 512 or 1024 dimensions, normalised; the default, 1024) and
 * {@code amazon.titan-embed-text-v1} (1536). Other Bedrock models take another request body: a new
 * {@link EmbeddingClient}.
 */
public final class BedrockEmbeddingClient implements EmbeddingClient {
    public static final String DEFAULT_MODEL = "amazon.titan-embed-text-v2:0";
    public static final int DEFAULT_DIMENSIONS = 1024;
    static final String SERVICE = "bedrock";
    private static final Set<Integer> V2_DIMENSIONS = Set.of(256, 512, 1024);
    private static final int V1_DIMENSIONS = 1536;
    private static final AwsV4HttpSigner SIGNER = AwsV4HttpSigner.create();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String region;
    private final String modelId;
    private final int dimensions;
    private final Supplier<? extends AwsCredentialsIdentity> credentials;
    private final HttpClient http;
    private final Duration timeout;

    BedrockEmbeddingClient(String region, String modelId, int dimensions, Supplier<? extends AwsCredentialsIdentity> credentials,
                           HttpClient http, Duration timeout) {
        validate(region, modelId, dimensions);
        this.region = region;
        this.modelId = modelId;
        this.dimensions = dimensions;
        this.credentials = credentials;
        this.http = http;
        this.timeout = timeout;
    }

    /** the client the server uses: credentials from the SDK's default chain, resolved on each call (the SDK caches them) */
    public static BedrockEmbeddingClient withDefaultCredentials(String region, String modelId, int dimensions) {
        validate(region, modelId, dimensions);
        DefaultCredentialsProvider chain = DefaultCredentialsProvider.builder().build();
        return new BedrockEmbeddingClient(region, modelId, dimensions, () -> chain.resolveIdentity().join(),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), Duration.ofSeconds(30));
    }

    /** refuses a model this client can't call and a dimension the model doesn't make */
    static void validate(String region, String modelId, int dimensions) {
        if (region == null || !region.matches("[a-z0-9-]+")) {
            throw new IllegalArgumentException("Not an AWS region: " + region);
        }
        if (isV2(modelId)) {
            if (!V2_DIMENSIONS.contains(dimensions)) {
                throw new IllegalArgumentException(modelId + " makes vectors of 256, 512 or 1024 numbers, not " + dimensions);
            }
        } else if (isV1(modelId)) {
            if (dimensions != V1_DIMENSIONS) {
                throw new IllegalArgumentException(modelId + " makes vectors of 1536 numbers, not " + dimensions);
            }
        } else {
            throw new IllegalArgumentException("Unsupported Bedrock model '" + modelId + "': this client calls Amazon Titan Text "
                    + "Embeddings (amazon.titan-embed-text-v2:0 or amazon.titan-embed-text-v1); another model needs its own EmbeddingClient");
        }
    }

    private static boolean isV2(String modelId) {
        return modelId != null && modelId.startsWith("amazon.titan-embed-text-v2");
    }

    private static boolean isV1(String modelId) {
        return modelId != null && modelId.startsWith("amazon.titan-embed-text-v1");
    }

    @Override
    public String model() {
        return "bedrock:" + modelId + " (" + dimensions + " dimensions)";
    }

    @Override
    public float[] embed(String text) throws IOException {
        byte[] body = requestBody(modelId, dimensions, text).getBytes(StandardCharsets.UTF_8);
        URI uri = URI.create("https://bedrock-runtime." + region + ".amazonaws.com/model/"
                + URLEncoder.encode(modelId, StandardCharsets.UTF_8) + "/invoke");
        AwsCredentialsIdentity identity;
        try {
            identity = credentials.get();
        } catch (RuntimeException e) {
            // the chain's message lists the providers it tried, never a secret; keep it short anyway
            throw new IOException("Bedrock: no AWS credentials from the default chain (environment, profile, task role or instance profile)");
        }
        SdkHttpRequest unsigned = SdkHttpRequest.builder()
                .method(SdkHttpMethod.POST)
                .uri(uri)
                .putHeader("content-type", "application/json")
                .putHeader("accept", "application/json")
                .putHeader("x-amz-content-sha256", sha256Hex(body))
                .build();
        SignedRequest signed = SIGNER.sign(r -> r.identity(identity)
                .request(unsigned)
                .payload(ContentStreamProvider.fromByteArrayUnsafe(body))
                .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, SERVICE)
                .putProperty(AwsV4HttpSigner.REGION_NAME, region));
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        for (Map.Entry<String, List<String>> header : signed.request().headers().entrySet()) {
            if ("host".equalsIgnoreCase(header.getKey())) {
                continue; // java.net.http sets Host from the URI: the same value that was signed
            }
            for (String value : header.getValue()) {
                request.header(header.getKey(), value);
            }
        }
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Bedrock: interrupted");
        } catch (IOException e) {
            throw new IOException("Bedrock: " + region + " not reachable (" + e.getClass().getSimpleName() + ")");
        }
        if (response.statusCode() / 100 != 2) {
            throw new IOException("Bedrock answered HTTP " + response.statusCode() + ": " + errorMessage(response.body()));
        }
        return parseEmbedding(response.body());
    }

    /** the InvokeModel body of a Titan Text Embeddings model */
    static String requestBody(String modelId, int dimensions, String text) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("inputText", text);
        if (isV2(modelId)) {
            body.put("dimensions", dimensions);
            body.put("normalize", true);
        }
        return body.toString();
    }

    /** the {@code embedding} array of a Titan answer */
    static float[] parseEmbedding(String responseBody) throws IOException {
        JsonNode embedding;
        try {
            embedding = MAPPER.readTree(responseBody).path("embedding");
        } catch (IOException e) {
            throw new IOException("Bedrock: the answer is not JSON");
        }
        if (!embedding.isArray() || embedding.size() == 0) {
            throw new IOException("Bedrock: the answer has no embedding");
        }
        float[] vector = new float[embedding.size()];
        for (int i = 0; i < vector.length; i++) {
            if (!embedding.get(i).isNumber()) {
                throw new IOException("Bedrock: the embedding holds a value that is not a number");
            }
            vector[i] = embedding.get(i).floatValue();
        }
        return vector;
    }

    /** the {@code message} of a Bedrock error body, or the start of the body */
    static String errorMessage(String body) {
        if (body == null) {
            return "";
        }
        try {
            JsonNode message = MAPPER.readTree(body).path("message");
            if (message.isTextual()) {
                return message.asText();
            }
        } catch (IOException ignored) {
            // not JSON: the raw body, cut
        }
        return body.length() > 300 ? body.substring(0, 300) : body;
    }

    private static String sha256Hex(byte[] body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(body);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
