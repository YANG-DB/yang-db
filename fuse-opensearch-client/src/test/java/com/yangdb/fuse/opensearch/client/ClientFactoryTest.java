package com.yangdb.fuse.opensearch.client;

import org.apache.hc.core5.http.HttpHost;
import org.junit.Test;
import org.opensearch.transport.client.Client;
import org.opensearch.common.settings.Settings;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ClientFactoryTest {

    @Test
    public void explicitHttpPortWins() {
        assertEquals(9201, ClientFactory.resolveHttpPort(9201, 9300));
    }

    @Test
    public void transportPortMapsToHttpPortMinus100() {
        assertEquals(9200, ClientFactory.resolveHttpPort(null, 9300));
        assertEquals(9360, ClientFactory.resolveHttpPort(null, 9460));
        assertEquals(9200, ClientFactory.httpPortFromTransportPort(9300));
    }

    @Test
    public void noPortAtAllMeans9200() {
        assertEquals(ClientFactory.DEFAULT_HTTP_PORT, ClientFactory.resolveHttpPort(null, null));
    }

    @Test
    public void hostsParse() {
        assertEquals(new HttpHost("http", "opensearch", 9200), ClientFactory.toHttpHost("opensearch", 9200));
        assertEquals(new HttpHost("http", "10.0.0.1", 9201), ClientFactory.toHttpHost(" 10.0.0.1:9201 ", 9200));
        assertEquals(new HttpHost("https", "os.example", 443), ClientFactory.toHttpHost("https://os.example:443", 9200));
        assertEquals(new HttpHost("https", "os.example", 9200), ClientFactory.toHttpHost("https://os.example", 9200));
    }

    @Test
    public void remoteBuildsABridgeWithoutConnecting() {
        // like the TransportClient, construction is lazy: no cluster needs to be up
        try (Client client = ClientFactory.remote(Arrays.asList("localhost", "127.0.0.1:9201"), 9200,
                Settings.builder().put("cluster.name", "Dragons").build())) {
            assertTrue(client instanceof RestBridgeClient);
            assertEquals("Dragons", client.settings().get("cluster.name"));
            assertEquals(2, ((RestBridgeClient) client).restClient().getLowLevelClient().getNodes().size());
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void noHostsIsAnError() {
        ClientFactory.remote(new String[0], 9200, Settings.EMPTY);
    }

    // ---- F1b: characterization of today's behaviour (no auth keys), then opensearch.auth.* ----

    @Test
    public void testRemoteWithoutAuthKeysKeepsSettingsAndNeedsNoCredentials() {
        Settings settings = Settings.builder().put("cluster.name", "Dragons").put("client.transport.ignore_cluster_name", true).build();
        try (Client client = ClientFactory.remote(Collections.singletonList(new HttpHost("http", "localhost", 9200)), settings)) {
            assertEquals("Dragons", client.settings().get("cluster.name"));
            assertEquals("true", client.settings().get("client.transport.ignore_cluster_name"));
            assertNull(client.settings().get(OpenSearchAuth.TYPE));
        }
        assertEquals(OpenSearchAuth.Type.NONE, OpenSearchAuth.from(Settings.EMPTY).type());
        assertEquals("none", OpenSearchAuth.from(Settings.EMPTY).toString());
    }

    @Test
    public void testAuthTypeNoneAndEmptyMeanNoCredentials() {
        assertEquals(OpenSearchAuth.Type.NONE, OpenSearchAuth.from(Settings.builder().put(OpenSearchAuth.TYPE, "none").build()).type());
        assertEquals(OpenSearchAuth.Type.NONE, OpenSearchAuth.from(Settings.builder().put(OpenSearchAuth.TYPE, "").build()).type());
        assertEquals(OpenSearchAuth.Type.BASIC, OpenSearchAuth.from(basic("u", "p").put(OpenSearchAuth.TYPE, " BASIC ").build()).type());
    }

    @Test
    public void testRemoteClientSettingsDropThePassword() {
        try (Client client = ClientFactory.remote(new String[]{"https://os.example:443"}, 9200, basic("yangdb", "s3cr3t").build())) {
            assertNull(client.settings().get(OpenSearchAuth.PASSWORD));
            assertEquals("yangdb", client.settings().get(OpenSearchAuth.USERNAME));
            assertFalse(client.settings().toString().contains("s3cr3t"));
        }
    }

    @Test
    public void testAuthDescriptionShowsTypeButNeverThePassword() {
        String basic = OpenSearchAuth.from(basic("yangdb", "s3cr3t").build()).toString();
        assertEquals("basic (user yangdb)", basic);
        String sigv4 = OpenSearchAuth.from(Settings.builder().put(OpenSearchAuth.TYPE, "sigv4")
                .put(OpenSearchAuth.REGION, "eu-west-1").build()).toString();
        assertEquals("sigv4 (region eu-west-1, service es)", sigv4);
    }

    @Test
    public void testHostWithCredentialsIsRefusedWithoutEchoingThem() {
        try {
            ClientFactory.toHttpHost("https://admin:s3cr3t@os.example:443", 9200);
            fail("credentials in a host must be refused");
        } catch (IllegalArgumentException e) {
            assertFalse(e.getMessage(), e.getMessage().contains("s3cr3t"));
            assertTrue(e.getMessage(), e.getMessage().contains("opensearch.auth.type = basic"));
        }
    }

    @Test
    public void testUnknownAuthTypeIsRefused() {
        assertRefused(Settings.builder().put(OpenSearchAuth.TYPE, "kerberos").build(), "none, basic or sigv4");
    }

    @Test
    public void testBasicNeedsUsernameAndPassword() {
        assertRefused(Settings.builder().put(OpenSearchAuth.TYPE, "basic").put(OpenSearchAuth.USERNAME, "u").build(),
                OpenSearchAuth.PASSWORD);
        assertRefused(Settings.builder().put(OpenSearchAuth.TYPE, "basic").put(OpenSearchAuth.PASSWORD, "p").build(),
                OpenSearchAuth.USERNAME);
    }

    @Test
    public void testSigv4NeedsRegionAndAKnownService() {
        assertRefused(Settings.builder().put(OpenSearchAuth.TYPE, "sigv4").build(), OpenSearchAuth.REGION);
        assertRefused(Settings.builder().put(OpenSearchAuth.TYPE, "sigv4").put(OpenSearchAuth.REGION, "eu-west-1")
                .put(OpenSearchAuth.SERVICE, "s3").build(), "es (OpenSearch Service) or aoss");
        OpenSearchAuth aoss = OpenSearchAuth.from(Settings.builder().put(OpenSearchAuth.TYPE, "sigv4")
                .put(OpenSearchAuth.REGION, "eu-west-1").put(OpenSearchAuth.SERVICE, "aoss").build());
        assertEquals("aoss", aoss.service());
    }

    @Test
    public void testRemoteRefusesBadAuthConfigAtStartup() {
        try {
            ClientFactory.remote(new String[]{"localhost"}, 9200, Settings.builder().put(OpenSearchAuth.TYPE, "sigv4").build());
            fail("sigv4 without a region must be refused");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains(OpenSearchAuth.REGION));
        }
    }

    @Test
    public void testKeysCopiesOnlyThePresentAuthKeys() {
        Map<String, String> config = new HashMap<>();
        config.put(OpenSearchAuth.TYPE, "basic");
        config.put(OpenSearchAuth.USERNAME, "yangdb");
        config.put(OpenSearchAuth.PASSWORD, "s3cr3t");
        config.put("opensearch.hosts", "ignored");
        Map<String, String> keys = OpenSearchAuth.keys(config::containsKey, config::get);
        assertEquals(3, keys.size());
        assertEquals("s3cr3t", keys.get(OpenSearchAuth.PASSWORD));
        assertTrue(OpenSearchAuth.keys(k -> false, k -> "x").isEmpty());
    }

    private static Settings.Builder basic(String username, String password) {
        return Settings.builder().put(OpenSearchAuth.TYPE, "basic").put(OpenSearchAuth.USERNAME, username)
                .put(OpenSearchAuth.PASSWORD, password);
    }

    private static void assertRefused(Settings settings, String messagePart) {
        try {
            OpenSearchAuth.from(settings);
            fail("expected a refusal mentioning " + messagePart);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(messagePart));
        }
    }

    @Test
    public void testAHostWithCredentialsIsRefusedWithoutEchoingThem() {
        for (String host : new String[]{"https://yangdb:hunter2@os.example:443", "yangdb:hunter2@os.example"}) {
            try {
                ClientFactory.toHttpHost(host, 9200);
                org.junit.Assert.fail("accepted " + host);
            } catch (IllegalArgumentException e) {
                org.junit.Assert.assertFalse(e.getMessage(), e.getMessage().contains("hunter2"));
            }
        }
    }
}
