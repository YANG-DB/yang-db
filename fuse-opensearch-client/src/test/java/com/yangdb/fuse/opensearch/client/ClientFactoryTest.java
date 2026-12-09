package com.yangdb.fuse.opensearch.client;

import org.apache.hc.core5.http.HttpHost;
import org.junit.Test;
import org.opensearch.transport.client.Client;
import org.opensearch.common.settings.Settings;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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
