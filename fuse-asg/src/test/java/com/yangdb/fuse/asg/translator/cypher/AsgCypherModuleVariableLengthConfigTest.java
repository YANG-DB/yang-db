package com.yangdb.fuse.asg.translator.cypher;

import com.typesafe.config.ConfigFactory;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** F2.2: query.variableLength.maxHops, default 5, allowed 1..8 (the owner's answer to question 3) */
public class AsgCypherModuleVariableLengthConfigTest {

    @Test
    public void testMaxHopsDefaultsToFive() {
        assertEquals(5, AsgCypherModule.variableLengthMaxHops(ConfigFactory.empty()));
        assertEquals(5, AsgCypherModule.variableLengthMaxHops(null));
    }

    @Test
    public void testMaxHopsTakesTheConfiguredValue() {
        assertEquals(8, AsgCypherModule.variableLengthMaxHops(ConfigFactory.parseString("query.variableLength.maxHops = 8")));
        assertEquals(1, AsgCypherModule.variableLengthMaxHops(ConfigFactory.parseString("query.variableLength.maxHops = 1")));
    }

    @Test
    public void testTheShortestPathKeyDoesNotSetIt() {
        assertEquals(5, AsgCypherModule.variableLengthMaxHops(ConfigFactory.parseString("query.shortestPath.maxHops = 2")));
        assertEquals(4, AsgCypherModule.shortestPathMaxHops(ConfigFactory.parseString("query.variableLength.maxHops = 2")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testMaxHopsOverEightStopsTheEngine() {
        AsgCypherModule.variableLengthMaxHops(ConfigFactory.parseString("query.variableLength.maxHops = 9"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testMaxHopsBelowOneStopsTheEngine() {
        AsgCypherModule.variableLengthMaxHops(ConfigFactory.parseString("query.variableLength.maxHops = 0"));
    }
}
