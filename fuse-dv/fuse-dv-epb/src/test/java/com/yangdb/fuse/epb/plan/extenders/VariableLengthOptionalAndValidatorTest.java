package com.yangdb.fuse.epb.plan.extenders;

import com.yangdb.fuse.epb.plan.validation.M1PlanValidator;
import com.yangdb.fuse.epb.plan.validation.M2PlanValidator;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.composite.OptionalOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import static com.yangdb.fuse.model.OntologyTestUtils.FIRE;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;

/**
 * F2.2 PR 4 (left untested by PR 3): the plan validators accept a {@link RelationRangeOp}, from either end, as they
 * accept the one hop; and an OPTIONAL MATCH over a marked relationship keeps the range op, with its (n, m), inside
 * the OptionalOp the optional extender makes.
 */
public class VariableLengthOptionalAndValidatorTest {
    /** (A:Dragon)-[2:fire*1..3]->(B:Dragon), or (A) OPTIONAL MATCH (A)-[2:fire*1..3]->(B) */
    private static AsgQuery query(boolean optional) {
        AsgQuery.Builder builder = AsgQuery.Builder.start("vl", "Dragons").next(typed(1, DRAGON.type, "A"));
        if (optional) {
            builder = builder.next(optional(10));
        }
        AsgQuery query = builder.next(rel(2, FIRE.getrType(), Rel.Direction.R)).next(typed(3, DRAGON.type, "B")).build();
        query.setVariableLength(new AsgVariableLength(2, 1, 3));
        return query;
    }

    private static <T extends EBase> AsgEBase<T> at(AsgQuery query, int eNum) {
        return AsgQueryUtil.element$(query, eNum);
    }

    private static void assertValid(Plan plan, AsgQuery query) {
        for (ValidationResult result : new ValidationResult[]{
                new M1PlanValidator().isPlanValid(plan, query), new M2PlanValidator().isPlanValid(plan, query)}) {
            Assert.assertTrue(plan + ": " + result, result.valid());
        }
    }

    @Test
    public void testValidatorsAcceptTheRangeOpFromEitherEnd() {
        AsgQuery query = query(false);
        assertValid(new Plan(new EntityOp(at(query, 1)), new RelationRangeOp(at(query, 2), 1, 3), new EntityOp(at(query, 3))), query);
        assertValid(new Plan(new EntityOp(at(query, 3)),
                new RelationRangeOp(at(query, 2), Rel.Direction.L, 1, 3), new EntityOp(at(query, 1))), query);
    }

    @Test
    public void testOptionalMatchKeepsTheRangeOpInsideTheOptionalOp() {
        AsgQuery query = query(true);
        Plan plan = new Plan(new EntityOp(at(query, 1)), RelationRangeOp.of(query, at(query, 2)), new EntityOp(at(query, 3)));
        List<Plan> extended = new ArrayList<>();
        new OptionalInitialExtensionStrategy().extendPlan(Optional.of(plan), query).forEach(extended::add);
        Assert.assertEquals(1, extended.size());
        List<PlanOp> ops = extended.get(0).getOps();
        Assert.assertTrue(extended.toString(), ops.get(ops.size() - 1) instanceof OptionalOp);
        RelationRangeOp range = (RelationRangeOp) ((OptionalOp) ops.get(ops.size() - 1)).getOps().stream()
                .filter(op -> op instanceof RelationRangeOp).findFirst()
                .orElseThrow(() -> new AssertionError("no range op in " + extended));
        Assert.assertEquals(1, range.getMinHops());
        Assert.assertEquals(3, range.getMaxHops());
    }
}
