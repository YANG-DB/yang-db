package com.yangdb.fuse.model.execution.plan.relation;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.query.Rel;
import org.junit.Test;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

/** F2.2: {@link RelationRangeOp#of} builds the range op for the marked relationship only */
public class RelationRangeOpTest {
    /** (A:Dragon)-[2:fire]->(B:Dragon)-[4:fire]->(C:Dragon) */
    private static AsgQuery chain() {
        return AsgQuery.Builder.start("Q", "Dragons")
                .next(typed(1, "Dragon", "A"))
                .next(rel(2, "fire", Rel.Direction.R))
                .next(typed(3, "Dragon", "B"))
                .next(rel(4, "fire", Rel.Direction.R))
                .next(typed(5, "Dragon", "C"))
                .build();
    }

    @Test
    public void testUnmarkedQueryGetsAOneHopRelationOp() {
        AsgQuery query = chain();
        AsgEBase<Rel> relation = AsgQueryUtil.element$(query, 2);
        RelationOp op = RelationRangeOp.of(query, relation);
        assertEquals(RelationOp.class, op.getClass());
        assertSame(relation, op.getAsgEbase());
        assertEquals(RelationOp.class, RelationRangeOp.of(query, relation, Rel.Direction.L).getClass());
    }

    @Test
    public void testMarkedRelationGetsARangeOpOnItsNodeWithItsHops() {
        AsgQuery query = chain();
        query.setVariableLength(new AsgVariableLength(4, 2, 5));
        AsgEBase<Rel> relation = AsgQueryUtil.element$(query, 4);
        RelationRangeOp op = (RelationRangeOp) RelationRangeOp.of(query, relation);
        assertSame(relation, op.getAsgEbase());
        assertEquals(2, op.getMinHops());
        assertEquals(5, op.getMaxHops());
        assertEquals("the other relationship stays one hop", RelationOp.class,
                RelationRangeOp.of(query, AsgQueryUtil.element$(query, 2)).getClass());
    }

    @Test
    public void testReversedRangeOpFlipsTheDirectionOnACopyAndKeepsTheHops() {
        AsgQuery query = chain();
        query.setVariableLength(new AsgVariableLength(2, 1, 3));
        AsgEBase<Rel> relation = AsgQueryUtil.element$(query, 2);
        RelationRangeOp op = (RelationRangeOp) RelationRangeOp.of(query, relation, Rel.Direction.L);
        assertNotSame(relation, op.getAsgEbase());
        assertEquals(Rel.Direction.L, op.getAsgEbase().geteBase().getDir());
        assertEquals(Rel.Direction.R, relation.geteBase().getDir());
        assertEquals(1, op.getMinHops());
        assertEquals(3, op.getMaxHops());
        assertEquals(op.getAsgEbase().toString(), op.toString().replaceAll("^RelationRangeOp\\((.*)\\)\\*1\\.\\.3$", "$1"));
    }
}
