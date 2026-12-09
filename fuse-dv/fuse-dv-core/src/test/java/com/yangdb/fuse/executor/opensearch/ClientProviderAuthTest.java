package com.yangdb.fuse.executor.opensearch;

import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import org.junit.Test;
import org.opensearch.transport.client.Client;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** F1b: the graph cluster's client gets opensearch.auth.* from {@link OpensearchGraphConfiguration#getClusterAuth()}. */
public class ClientProviderAuthTest {

    private static OpensearchGraphConfiguration configuration(Map<String, String> auth) {
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setClusterHosts(new String[]{"localhost"});
        configuration.setClusterHttpPort(9200);
        configuration.setClusterName("Dragons");
        configuration.setClusterAuth(auth);
        return configuration;
    }

    @Test
    public void testGraphClientGetsTheAuthKeysButKeepsNoPassword() {
        Map<String, String> auth = new HashMap<>();
        auth.put("opensearch.auth.type", "basic");
        auth.put("opensearch.auth.username", "yangdb");
        auth.put("opensearch.auth.password", "s3cr3t");
        OpensearchGraphConfiguration configuration = configuration(auth);
        try (Client client = new ClientProvider(false, configuration).get()) {
            assertEquals("Dragons", client.settings().get("cluster.name"));
            assertEquals("basic", client.settings().get("opensearch.auth.type"));
            assertNull(client.settings().get("opensearch.auth.password"));
        }
        // the auth keys are not Commons properties, so a dump of the configuration doesn't show them
        assertFalse(configuration.containsKey("opensearch.auth.password"));
    }

    @Test
    public void testGraphClientWithoutAuthKeysIsUnchanged() {
        try (Client client = new ClientProvider(false, configuration(new HashMap<>())).get()) {
            assertEquals("Dragons", client.settings().get("cluster.name"));
            assertNull(client.settings().get("opensearch.auth.type"));
        }
    }
}
