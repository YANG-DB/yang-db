package com.yangdb.fuse.opensearch.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.client.Request;
import org.opensearch.client.RequestOptions;
import org.opensearch.client.RestClient;
import org.opensearch.client.RestClientBuilder;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.builder.SearchSourceBuilder;
import org.opensearch.transport.client.Client;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * F1b SigV4: requests go through the real async HttpClient 5 of the REST client to a stub HTTP server, which records
 * what arrived on the wire. Each test then signs the <i>received</i> request again with the AWS SDK's own signer, at the
 * same time and with the same credentials, and checks the {@code Authorization} header matches: the method, path,
 * query, host and body bytes that were signed are the ones that were sent. No AWS account is involved.
 */
public class SigV4ExecHandlerTest {
    private static final String ACCESS_KEY = "AKIDEXAMPLE";
    private static final String SECRET_KEY = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";
    private static final Instant SIGNING_TIME = Instant.parse("2026-12-09T10:15:30Z");
    private static final Clock FIXED = Clock.fixed(SIGNING_TIME, ZoneOffset.UTC);
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private HttpServer server;
    private final List<Received> received = Collections.synchronizedList(new ArrayList<>());
    private String responseBody = "{}";

    static final class Received {
        String method;
        String rawUri;
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        byte[] body;
    }

    @Before
    public void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::record);
        server.start();
    }

    @After
    public void stopStub() {
        server.stop(0);
        System.clearProperty("aws.accessKeyId");
        System.clearProperty("aws.secretAccessKey");
        System.clearProperty("aws.sessionToken");
    }

    private void record(HttpExchange exchange) throws IOException {
        Received r = new Received();
        r.method = exchange.getRequestMethod();
        r.rawUri = exchange.getRequestURI().toString();
        exchange.getRequestHeaders().forEach((name, values) -> r.headers.put(name, String.join(",", values)));
        try (InputStream in = exchange.getRequestBody()) {
            r.body = readAll(in);
        }
        received.add(r);
        byte[] answer = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, answer.length);
        exchange.getResponseBody().write(answer);
        exchange.close();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private HttpHost stubHost() {
        return new HttpHost("http", "127.0.0.1", server.getAddress().getPort());
    }

    private RestClient signingClient(String service, AwsCredentialsIdentity credentials, boolean compression) {
        SigV4ExecHandler signer = new SigV4ExecHandler(() -> credentials, "eu-west-1", service, FIXED);
        RestClientBuilder builder = RestClient.builder(stubHost())
                .setCompressionEnabled(compression)
                .setHttpClientConfigCallback(http -> http.addExecInterceptorFirst("sigv4", signer));
        return builder.build();
    }

    /** Signs the request as received with the SDK's signer and returns the expected {@code Authorization}. */
    private static String expectedAuthorization(Received r, AwsCredentialsIdentity credentials, String service, Instant time) {
        SdkHttpRequest request = SdkHttpRequest.builder()
                .method(SdkHttpMethod.fromValue(r.method))
                .uri(URI.create("http://" + r.headers.get("Host") + r.rawUri))
                .putHeader(SigV4ExecHandler.CONTENT_SHA256, SigV4ExecHandler.sha256Hex(r.body))
                .build();
        return AwsV4HttpSigner.create().sign(s -> s.identity(credentials)
                        .request(request)
                        .payload(ContentStreamProvider.fromByteArrayUnsafe(r.body))
                        .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, service)
                        .putProperty(AwsV4HttpSigner.REGION_NAME, "eu-west-1")
                        .putProperty(AwsV4HttpSigner.SIGNING_CLOCK, Clock.fixed(time, ZoneOffset.UTC)))
                .request().firstMatchingHeader("Authorization").orElse(null);
    }

    private Received only() {
        assertEquals(1, received.size());
        return received.get(0);
    }

    @Test
    public void testSearchBodyIsSignedAsSent() throws IOException {
        AwsCredentialsIdentity credentials = AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY);
        String body = "{\"query\":{\"term\":{\"name\":\"Dragon é\"}}}";
        try (RestClient client = signingClient("es", credentials, false)) {
            Request request = new Request("POST", "/idx_a,idx_b/_search");
            request.addParameter("scroll", "1m");
            request.addParameter("size", "10");
            request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
            client.performRequest(request);
        }
        Received r = only();
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), r.body);
        assertEquals(SigV4ExecHandler.sha256Hex(r.body), r.headers.get(SigV4ExecHandler.CONTENT_SHA256));
        assertEquals(AMZ_DATE.format(SIGNING_TIME), r.headers.get("X-Amz-Date"));
        String authorization = r.headers.get("Authorization");
        assertTrue(authorization, authorization.startsWith("AWS4-HMAC-SHA256 Credential=" + ACCESS_KEY + "/20261209/eu-west-1/es/aws4_request"));
        assertEquals(expectedAuthorization(r, credentials, "es", SIGNING_TIME), authorization);
    }

    @Test
    public void testBodylessGetSignsTheEmptyPayload() throws IOException {
        AwsCredentialsIdentity credentials = AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY);
        try (RestClient client = signingClient("es", credentials, false)) {
            client.performRequest(new Request("GET", "/_cluster/health"));
        }
        Received r = only();
        assertEquals(0, r.body.length);
        assertEquals(SigV4ExecHandler.sha256Hex(new byte[0]), r.headers.get(SigV4ExecHandler.CONTENT_SHA256));
        assertEquals(expectedAuthorization(r, credentials, "es", SIGNING_TIME), r.headers.get("Authorization"));
    }

    @Test
    public void testGzipBodyIsSignedAsCompressedOnTheWire() throws IOException {
        AwsCredentialsIdentity credentials = AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY);
        String body = "{\"query\":{\"match_all\":{}}}";
        try (RestClient client = signingClient("es", credentials, true)) {
            Request request = new Request("POST", "/idx/_search");
            request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
            client.performRequest(request);
        }
        Received r = only();
        assertEquals("gzip", r.headers.get("Content-Encoding"));
        try (InputStream unzipped = new GZIPInputStream(new java.io.ByteArrayInputStream(r.body))) {
            assertEquals(body, new String(readAll(unzipped), StandardCharsets.UTF_8));
        }
        assertEquals(expectedAuthorization(r, credentials, "es", SIGNING_TIME), r.headers.get("Authorization"));
    }

    @Test
    public void testServerlessSessionCredentialsSendTokenAndAossScope() throws IOException {
        AwsCredentialsIdentity credentials = AwsSessionCredentials.create(ACCESS_KEY, SECRET_KEY, "session-token-1");
        try (RestClient client = signingClient("aoss", credentials, false)) {
            Request request = new Request("PUT", "/idx/_doc/1");
            request.setEntity(new StringEntity("{\"a\":1}", ContentType.APPLICATION_JSON));
            client.performRequest(request);
        }
        Received r = only();
        assertEquals("session-token-1", r.headers.get("X-Amz-Security-Token"));
        assertTrue(r.headers.get("Authorization").contains("/eu-west-1/aoss/aws4_request"));
        assertEquals(expectedAuthorization(r, credentials, "aoss", SIGNING_TIME), r.headers.get("Authorization"));
    }

    @Test
    public void testClientFactoryBulkAndSearchThroughBridgeAreSigned() {
        // the factory's own path: the SDK's default chain (here, the aws.* system properties) and the system clock
        System.setProperty("aws.accessKeyId", ACCESS_KEY);
        System.setProperty("aws.secretAccessKey", SECRET_KEY);
        AwsCredentialsIdentity credentials = AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY);
        Settings settings = Settings.builder()
                .put(OpenSearchAuth.TYPE, "sigv4")
                .put(OpenSearchAuth.REGION, "eu-west-1")
                .build();
        responseBody = "{\"took\":1,\"errors\":false,\"items\":[]}";
        try (Client client = ClientFactory.remote(Collections.singletonList(stubHost()), settings)) {
            BulkRequest bulk = new BulkRequest()
                    .add(new IndexRequest("people").id("1").source("{\"name\":\"Ann\"}", XContentType.JSON))
                    .add(new IndexRequest("people").id("2").source("{\"name\":\"Bob\"}", XContentType.JSON));
            client.bulk(bulk).actionGet(10, TimeUnit.SECONDS);
            responseBody = "{\"took\":1,\"timed_out\":false,\"_shards\":{\"total\":1,\"successful\":1,\"skipped\":0,\"failed\":0},"
                    + "\"hits\":{\"total\":{\"value\":0,\"relation\":\"eq\"},\"max_score\":null,\"hits\":[]}}";
            client.search(new SearchRequest("people").source(new SearchSourceBuilder().query(QueryBuilders.termQuery("name", "Ann"))))
                    .actionGet(10, TimeUnit.SECONDS);
        }
        assertEquals(2, received.size());
        Received bulk = received.get(0);
        String ndjson = new String(bulk.body, StandardCharsets.UTF_8);
        assertTrue(ndjson, ndjson.contains("{\"name\":\"Ann\"}\n") && ndjson.contains("{\"name\":\"Bob\"}\n"));
        assertTrue(bulk.headers.get("Content-Type"), bulk.headers.get("Content-Type").contains("ndjson")
                || bulk.headers.get("Content-Type").contains("json"));
        for (Received r : received) {
            Instant time = ZonedDateTime.parse(r.headers.get("X-Amz-Date"), AMZ_DATE).toInstant();
            assertEquals(r.rawUri, expectedAuthorization(r, credentials, "es", time), r.headers.get("Authorization"));
        }
    }

    @Test
    public void testClientFactoryUpdateSettingsThroughBridgeIsSigned() {
        // Q49: the bulk-load profile's PUT /<index>/_settings goes through the same signed path as the other calls
        System.setProperty("aws.accessKeyId", ACCESS_KEY);
        System.setProperty("aws.secretAccessKey", SECRET_KEY);
        AwsCredentialsIdentity credentials = AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY);
        Settings settings = Settings.builder()
                .put(OpenSearchAuth.TYPE, "sigv4")
                .put(OpenSearchAuth.REGION, "eu-west-1")
                .build();
        responseBody = "{\"acknowledged\":true}";
        try (Client client = ClientFactory.remote(Collections.singletonList(stubHost()), settings)) {
            assertTrue(client.admin().indices().updateSettings(new UpdateSettingsRequest(
                    Settings.builder().put("index.refresh_interval", "-1").put("index.number_of_replicas", 0).build(), "people"))
                    .actionGet(10, TimeUnit.SECONDS).isAcknowledged());
        }
        Received r = only();
        assertEquals("PUT", r.method);
        assertTrue(r.rawUri, r.rawUri.startsWith("/people/_settings"));
        String body = new String(r.body, StandardCharsets.UTF_8);
        assertEquals("{\"index\":{\"number_of_replicas\":\"0\",\"refresh_interval\":\"-1\"}}", body);
        Instant time = ZonedDateTime.parse(r.headers.get("X-Amz-Date"), AMZ_DATE).toInstant();
        assertEquals(expectedAuthorization(r, credentials, "es", time), r.headers.get("Authorization"));
    }

    @Test
    public void testNoneSendsNoCredentials() throws IOException {
        try (RestClient client = ClientFactory.builder(Collections.singletonList(stubHost()), Settings.EMPTY).build()) {
            client.performRequest(new Request("GET", "/"));
        }
        Received r = only();
        assertNull(r.headers.get("Authorization"));
        assertNull(r.headers.get("X-Amz-Date"));
    }

    @Test
    public void testBasicSendsPreemptiveHeaderOnFirstRequest() throws IOException {
        Settings settings = Settings.builder()
                .put(OpenSearchAuth.TYPE, "basic")
                .put(OpenSearchAuth.USERNAME, "yangdb")
                .put(OpenSearchAuth.PASSWORD, "s3cr3t:with-colon")
                .build();
        try (RestClient client = ClientFactory.builder(Collections.singletonList(stubHost()), settings).build()) {
            client.performRequest(new Request("GET", "/"));
        }
        Received r = only();
        String expected = "Basic " + java.util.Base64.getEncoder()
                .encodeToString("yangdb:s3cr3t:with-colon".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, r.headers.get("Authorization"));
        assertFalse(r.headers.containsKey("X-Amz-Date"));
    }

    @Test
    public void testHttpsDefaultPortHostHeaderIsTheSignedOne() throws IOException {
        // HttpUriRequestProducer puts the port in the authority (":443"); the signer drops a default port. The handler
        // sets Host itself, so the client can't later send a Host that differs from the signed one.
        org.apache.hc.core5.http.message.BasicHttpRequest request = new org.apache.hc.core5.http.message.BasicHttpRequest(
                "GET", new HttpHost("https", "search-graph.eu-west-1.es.amazonaws.com", 443), "/_cluster/health");
        new SigV4ExecHandler(() -> AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY), "eu-west-1", "es", FIXED)
                .sign(request, new byte[0]);
        assertEquals("search-graph.eu-west-1.es.amazonaws.com", request.getFirstHeader("Host").getValue());
        String authorization = request.getFirstHeader("Authorization").getValue();
        assertTrue(authorization, authorization.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date,"));
    }

    @Test
    public void testDrainReadsAWholeMultiChunkBody() throws IOException {
        byte[] big = new byte[200_000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) ('a' + i % 26);
        }
        byte[] drained = SigV4ExecHandler.drain(new org.opensearch.client.nio.HttpEntityAsyncEntityProducer(
                new org.apache.hc.core5.http.io.entity.ByteArrayEntity(big, ContentType.APPLICATION_JSON)));
        assertArrayEquals(big, drained);
        assertNotNull(SigV4ExecHandler.sha256Hex(drained));
    }
}
