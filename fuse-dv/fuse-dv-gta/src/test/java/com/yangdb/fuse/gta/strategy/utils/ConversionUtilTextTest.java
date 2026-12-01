package com.yangdb.fuse.gta.strategy.utils;

import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.junit.Assert;
import org.junit.Test;
import org.unipop.process.predicate.Text;

import java.util.Arrays;

/**
 * KNOWN_ISSUES Q27-Q30: every text operator becomes a text predicate. contains and ends with are wildcard patterns of
 * the literal value, whose own wildcard characters are escaped.
 */
public class ConversionUtilTextTest {
    private static void assertConverts(ConstraintOp op, Object expr, Text.TextPredicate predicate, Object value) {
        P<?> p = ConversionUtil.convertConstraint(Constraint.of(op, expr));
        Assert.assertEquals(op.toString(), predicate, p.getBiPredicate());
        Assert.assertEquals(op.toString(), value, p.getValue());
    }

    @Test
    public void stringOperators() {
        assertConverts(ConstraintOp.contains, "rax", Text.TextPredicate.LIKE, "*rax*");
        assertConverts(ConstraintOp.notContains, "rax", Text.TextPredicate.UNLIKE, "*rax*");
        assertConverts(ConstraintOp.startsWith, "Ted", Text.TextPredicate.PREFIX, "Ted");
        assertConverts(ConstraintOp.notStartsWith, "Ted", Text.TextPredicate.UNPREFIX, "Ted");
        assertConverts(ConstraintOp.endsWith, "thrax", Text.TextPredicate.LIKE, "*thrax");
        assertConverts(ConstraintOp.notEndsWith, "thrax", Text.TextPredicate.UNLIKE, "*thrax");
    }

    @Test
    public void fullTextOperators() {
        assertConverts(ConstraintOp.match, "tenetur", Text.TextPredicate.MATCH, "tenetur");
        assertConverts(ConstraintOp.match_phrase, "tenetur velit", Text.TextPredicate.MATCH_PHRASE, "tenetur velit");
        assertConverts(ConstraintOp.notMatch, "tenetur", Text.TextPredicate.UNMATCH, "tenetur");
        assertConverts(ConstraintOp.fuzzyEq, "teneter", Text.TextPredicate.FUZZY, "teneter");
        assertConverts(ConstraintOp.fuzzyNe, "teneter", Text.TextPredicate.UNFUZZY, "teneter");
    }

    @Test
    public void wildcardCharactersOfTheValueAreEscaped() {
        assertConverts(ConstraintOp.contains, "a*b?c\\d", Text.TextPredicate.LIKE, "*a\\*b\\?c\\\\d*");
        Assert.assertEquals(Arrays.asList("*x", "*y"), ConversionUtil.wildcard(Arrays.asList("x", "y"), "*", ""));
    }
}
