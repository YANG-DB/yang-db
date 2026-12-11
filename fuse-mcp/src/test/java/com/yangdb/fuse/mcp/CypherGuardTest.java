package com.yangdb.fuse.mcp;

import org.junit.Assert;
import org.junit.Test;

public class CypherGuardTest {
    private static void refused(String cypher, String keyword) {
        try {
            CypherGuard.requireReadOnly(cypher);
            Assert.fail("should be refused: " + cypher);
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(keyword));
        }
    }

    @Test
    public void testWriteClausesAreRefused() {
        refused("CREATE (n:Dragon {name: 'x'})", "CREATE");
        refused("match (n) merge (m:Person)", "MERGE");
        refused("MATCH (n) DELETE n", "DELETE");
        refused("MATCH (n) DETACH DELETE n", "DETACH");
        refused("MATCH (n) SET n.name = 'x'", "SET");
        refused("MATCH (n) REMOVE n.name", "REMOVE");
        refused("DROP INDEX x", "DROP");
        refused("MATCH (n)\nWITH n\nCreate (m)", "CREATE");
    }

    @Test
    public void testReadQueriesPass() {
        CypherGuard.requireReadOnly("MATCH (d:Dragon)-[f:Fire]->(e:Dragon) WHERE d.color = 'RED' RETURN d.name, f.temperature LIMIT 5");
    }

    @Test
    public void testKeywordsInsideLiteralsAndCommentsAndPropertyNamesPass() {
        CypherGuard.requireReadOnly("MATCH (n) WHERE n.name = 'create or delete' RETURN n");
        CypherGuard.requireReadOnly("MATCH (n) WHERE n.name = \"set\" RETURN n");
        CypherGuard.requireReadOnly("MATCH (n) // DELETE everything\nRETURN n");
        CypherGuard.requireReadOnly("MATCH (n) /* DROP */ RETURN n.set, n.create");
        CypherGuard.requireReadOnly("MATCH (n:`Drop`) RETURN n");
    }

    @Test
    public void testEmptyQueryIsRefused() {
        refused("  ", "empty");
        refused(null, "empty");
    }
}
