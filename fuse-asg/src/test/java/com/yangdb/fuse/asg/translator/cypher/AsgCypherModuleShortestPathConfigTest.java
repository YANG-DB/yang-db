package com.yangdb.fuse.asg.translator.cypher;

import com.typesafe.config.ConfigFactory;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** F2.1: the config key query.shortestPath.maxHops (default 4, allowed 1..6; the engine refuses any other value). */
public class AsgCypherModuleShortestPathConfigTest {

    @Test
    public void testMaxHopsDefaultsToFour() {
        assertEquals(4, AsgCypherModule.shortestPathMaxHops(ConfigFactory.empty()));
        assertEquals(4, AsgCypherModule.shortestPathMaxHops(null));
    }

    @Test
    public void testMaxHopsTakesTheConfiguredValue() {
        assertEquals(6, AsgCypherModule.shortestPathMaxHops(ConfigFactory.parseString("query.shortestPath.maxHops = 6")));
        assertEquals(1, AsgCypherModule.shortestPathMaxHops(ConfigFactory.parseString("query.shortestPath.maxHops = 1")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testMaxHopsOverSixStopsTheEngine() {
        AsgCypherModule.shortestPathMaxHops(ConfigFactory.parseString("query.shortestPath.maxHops = 7"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testMaxHopsBelowOneStopsTheEngine() {
        AsgCypherModule.shortestPathMaxHops(ConfigFactory.parseString("query.shortestPath.maxHops = 0"));
    }
}
