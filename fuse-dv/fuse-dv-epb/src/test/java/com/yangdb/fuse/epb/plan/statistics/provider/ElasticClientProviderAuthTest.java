package com.yangdb.fuse.epb.plan.statistics.provider;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.epb.plan.statistics.configuration.StatConfig;
import org.junit.Test;
import org.opensearch.transport.client.Client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** F1b: the statistics client gets the same opensearch.auth.* keys as the graph cluster (F1 decision 10). */
public class ElasticClientProviderAuthTest {
    private static final String STAT_KEYS = "opensearch.stat { cluster.name = stats, hosts = [localhost], port = 9300,"
            + " http.port = 9200, index.name = stat, type.term.name = t, type.string.name = s, type.numeric.name = n,"
            + " type.global.name = g, count.field = count, cardinality.field = cardinality }\n";

    @Test
    public void testStatisticsClientUsesTheSharedAuthKeys() {
        Config conf = ConfigFactory.parseString(STAT_KEYS
                + "opensearch.auth { type = basic, username = yangdb, password = \"s3cr3t\" }");
        StatConfig statConfig = new StatConfig(conf);
        assertEquals("s3cr3t", statConfig.getStatAuth().get("opensearch.auth.password"));
        try (Client client = new ElasticClientProvider(statConfig).getStatClient()) {
            assertEquals("basic", client.settings().get("opensearch.auth.type"));
            assertEquals("yangdb", client.settings().get("opensearch.auth.username"));
            assertNull(client.settings().get("opensearch.auth.password"));
        }
    }

    @Test
    public void testStatisticsClientWithoutAuthKeysHasNone() {
        StatConfig statConfig = new StatConfig(ConfigFactory.parseString(STAT_KEYS));
        assertTrue(statConfig.getStatAuth().isEmpty());
        try (Client client = new ElasticClientProvider(statConfig).getStatClient()) {
            assertNull(client.settings().get("opensearch.auth.type"));
        }
    }
}
