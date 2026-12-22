package com.yangdb.fuse.asg.strategy;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * F2.2 PR 2 risk ("the ASG rewrite drops or copies the mark"): the planner reads the {@link AsgVariableLength} mark
 * after the M2 rewrite, so the rewrite must keep it, and its eNum must still name the same relationship.
 */
public class CypherVariableLengthM2Test {
    private static M2CypherPipelineTestSupport pipeline;

    @BeforeClass
    public static void setUp() throws Exception {
        pipeline = new M2CypherPipelineTestSupport();
    }

    private static Rel marked(AsgQuery query) {
        AsgVariableLength mark = query.getVariableLength();
        assertNotNull("the rewrite keeps the mark", mark);
        AsgEBase<Rel> rel = AsgQueryUtil.<Rel>element(query, mark.getRelENum()).get();
        return rel.geteBase();
    }

    @Test
    public void testRewriteKeepsTheMarkOnTheSameRelationship() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Person)-[:own]->(d:Dragon)-[:fire*1..3]-(e:Dragon) WHERE a.name = 'x' RETURN *");
        assertEquals(1, query.getVariableLength().getMinHops());
        assertEquals(3, query.getVariableLength().getMaxHops());
        Rel rel = marked(query);
        assertEquals("fire", rel.getrType());
        assertEquals(Rel.Direction.RL, rel.getDir());
    }

    @Test
    public void testRewriteKeepsTheHopsInlinePropertiesUnderTheMarkedRelationship() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Dragon {name: 'x'})-[f:fire*2 {timestamp: 187}]->(b:Dragon) RETURN *");
        Rel rel = marked(query);
        AsgEBase<Rel> element = AsgQueryUtil.<Rel>element(query, query.getVariableLength().getRelENum()).get();
        assertSame(rel, element.geteBase());
        assertFalse(AsgQueryUtil.<Rel, RelPropGroup>bDescendants(element, RelPropGroup.class).isEmpty());
    }
}
