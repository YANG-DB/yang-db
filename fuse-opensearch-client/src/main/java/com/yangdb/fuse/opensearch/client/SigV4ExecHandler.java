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

import org.apache.hc.client5.http.async.AsyncExecCallback;
import org.apache.hc.client5.http.async.AsyncExecChain;
import org.apache.hc.client5.http.async.AsyncExecChainHandler;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.nio.AsyncEntityProducer;
import org.apache.hc.core5.http.nio.DataStreamChannel;
import org.opensearch.client.nio.HttpEntityAsyncEntityProducer;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;
import software.amazon.awssdk.http.auth.spi.signer.SignedRequest;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;
import software.amazon.awssdk.identity.spi.IdentityProvider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Signs every request with AWS Signature Version 4 (F1b, {@code opensearch.auth.type = sigv4}).
 * <p>
 * It is the first handler of the async HttpClient 5's exec chain, so it sees each request once, before retries and
 * redirects. SigV4 signs a hash of the body, and an async request interceptor only sees the body's details, so the
 * handler reads the whole body from the entity producer (the REST client builds every body in memory: search, bulk
 * NDJSON, gzip when compression is on), signs it, and passes a repeatable in-memory copy on down the chain.
 * <p>
 * Only {@code host} and the {@code x-amz-*} headers are signed, so headers the client adds later
 * ({@code Content-Length}, {@code Connection}) can't break the signature. The {@code Host} header is set here to the
 * value that was signed. Credentials and the signature are never logged.
 */
final class SigV4ExecHandler implements AsyncExecChainHandler {
    static final String CONTENT_SHA256 = "x-amz-content-sha256";
    /** a producer that writes nothing this many times in a row is a streaming body, which can't be signed */
    private static final int MAX_EMPTY_PRODUCE_CALLS = 1000;
    private static final AwsV4HttpSigner SIGNER = AwsV4HttpSigner.create();

    private final Supplier<? extends AwsCredentialsIdentity> credentials;
    private final String region;
    private final String service;
    private final Clock clock;

    SigV4ExecHandler(IdentityProvider<? extends AwsCredentialsIdentity> credentials, String region, String service) {
        this(() -> credentials.resolveIdentity().join(), region, service, null);
    }

    /** @param clock the signing time's clock; {@code null} for the system clock (tests pass a fixed one) */
    SigV4ExecHandler(Supplier<? extends AwsCredentialsIdentity> credentials, String region, String service, Clock clock) {
        this.credentials = credentials;
        this.region = region;
        this.service = service;
        this.clock = clock;
    }

    @Override
    public void execute(HttpRequest request, AsyncEntityProducer entityProducer, AsyncExecChain.Scope scope,
                        AsyncExecChain chain, AsyncExecCallback callback) throws HttpException, IOException {
        byte[] body = entityProducer == null ? new byte[0] : drain(entityProducer);
        AsyncEntityProducer replay = entityProducer == null ? null : new HttpEntityAsyncEntityProducer(new ByteArrayEntity(
                body, ContentType.parseLenient(entityProducer.getContentType()), entityProducer.getContentEncoding(),
                entityProducer.isChunked()));
        sign(request, body);
        chain.proceed(request, replay, scope, callback);
    }

    /** Adds the SigV4 headers ({@code Authorization}, {@code X-Amz-Date}, ...) for {@code body} to {@code request}. */
    void sign(HttpRequest request, byte[] body) throws IOException {
        URI uri;
        try {
            uri = request.getUri();
        } catch (URISyntaxException e) {
            throw new IOException("SigV4: the request has no valid URI", e);
        }
        SdkHttpRequest unsigned = SdkHttpRequest.builder()
                .method(SdkHttpMethod.fromValue(request.getMethod()))
                .uri(uri)
                .putHeader(CONTENT_SHA256, sha256Hex(body))
                .build();
        SignedRequest signed = SIGNER.sign(r -> {
            r.identity(credentials.get())
                    .request(unsigned)
                    .payload(ContentStreamProvider.fromByteArrayUnsafe(body))
                    .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, service)
                    .putProperty(AwsV4HttpSigner.REGION_NAME, region);
            if (clock != null) {
                r.putProperty(AwsV4HttpSigner.SIGNING_CLOCK, clock);
            }
        });
        for (Map.Entry<String, List<String>> header : signed.request().headers().entrySet()) {
            request.removeHeaders(header.getKey());
            for (String value : header.getValue()) {
                request.addHeader(header.getKey(), value);
            }
        }
    }

    /** Reads the whole body out of {@code producer}. */
    static byte[] drain(AsyncEntityProducer producer) throws IOException {
        CapturingChannel channel = new CapturingChannel();
        int emptyCalls = 0;
        while (!channel.ended) {
            int before = channel.bytes.size();
            producer.produce(channel);
            if (channel.bytes.size() == before && !channel.ended && ++emptyCalls > MAX_EMPTY_PRODUCE_CALLS) {
                throw new IOException("SigV4: the request body is streamed and can't be signed");
            }
        }
        return channel.bytes.toByteArray();
    }

    static String sha256Hex(byte[] body) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(body);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class CapturingChannel implements DataStreamChannel {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private boolean ended;

        @Override
        public void requestOutput() {
        }

        @Override
        public int write(ByteBuffer src) {
            int n = src.remaining();
            byte[] chunk = new byte[n];
            src.get(chunk);
            bytes.write(chunk, 0, n);
            return n;
        }

        @Override
        public void endStream() {
            ended = true;
        }

        @Override
        public void endStream(List<? extends Header> trailers) {
            ended = true;
        }
    }
}
