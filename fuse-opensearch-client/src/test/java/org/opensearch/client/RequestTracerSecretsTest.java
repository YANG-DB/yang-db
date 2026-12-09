package org.opensearch.client;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.Test;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * F1b: the OpenSearch REST client's request tracer (logger {@code tracer}, TRACE) writes each request as a
 * {@code curl} line. This test sits in the client's package to call that line builder directly with a request that
 * carries the basic-auth header and the SigV4 headers, and checks no credential reaches the line. It also checks the
 * shipped logback files pin the tracer and HttpClient 5's header log below the levels that would print them.
 */
public class RequestTracerSecretsTest {
    private static final String PASSWORD = "s3cr3t-pw";
    private static final String SIGNATURE = "Signature=deadbeefcafe";

    @Test
    public void testTraceLineCarriesNoAuthorizationOrSignature() throws Exception {
        HttpPost request = new HttpPost("/people/_search");
        request.setEntity(new StringEntity("{\"query\":{\"match_all\":{}}}", ContentType.APPLICATION_JSON));
        String basic = Base64.getEncoder().encodeToString(("yangdb:" + PASSWORD).getBytes(StandardCharsets.UTF_8));
        request.addHeader("Authorization", "Basic " + basic);
        request.addHeader("X-Amz-Security-Token", "session-token-1");
        request.addHeader("X-Amz-Date", "20261209T101530Z");

        String trace = RequestLogger.buildTraceRequest(request, new HttpHost("https", "os.example", 443));

        assertTrue(trace, trace.startsWith("curl -iX POST 'https://os.example:443/people/_search"));
        assertTrue(trace, trace.contains("match_all"));
        assertFalse(trace, trace.contains(basic));
        assertFalse(trace, trace.contains("Authorization"));
        assertFalse(trace, trace.contains("session-token-1"));
        assertFalse(trace, trace.contains(SIGNATURE));
    }

    @Test
    public void testShippedLogbackPinsTracerAndHeaderLogsAtInfo() throws Exception {
        for (String path : new String[]{"../distribution/resources/logConfig/logback.xml",
                "../distribution/resources/assembly/Dragons/logConfig/logback.xml"}) {
            Map<String, String> levels = loggerLevels(new File(path));
            assertEquals(path, "INFO", levels.get("tracer"));
            assertEquals(path, "INFO", levels.get("org.apache.hc.client5.http.headers"));
            assertEquals(path, "INFO", levels.get("org.apache.hc.client5.http.wire"));
        }
    }

    private static Map<String, String> loggerLevels(File logback) throws Exception {
        org.w3c.dom.NodeList loggers = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(logback)
                .getElementsByTagName("logger");
        Map<String, String> levels = new HashMap<>();
        for (int i = 0; i < loggers.getLength(); i++) {
            org.w3c.dom.Element logger = (org.w3c.dom.Element) loggers.item(i);
            levels.put(logger.getAttribute("name"), logger.getAttribute("level").toUpperCase());
        }
        return levels;
    }
}
