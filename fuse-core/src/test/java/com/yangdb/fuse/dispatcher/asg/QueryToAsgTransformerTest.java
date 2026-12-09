package com.yangdb.fuse.dispatcher.asg;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.Start;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.quant.Quant1;
import com.yangdb.fuse.model.query.quant.QuantType;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.query.Rel.Direction.R;

/**
 * Q13: the transformer is bound as a singleton (AsgModule), so one instance serves every query.
 * Each transform must return only the elements of its own query.
 */
public class QueryToAsgTransformerTest {

    private static Query threeHops() {
        return Query.Builder.instance().withName("q1").withOnt("Dragons")
                .withElements(Arrays.asList(
                        new Start(0, 1),
                        new ETyped(1, "A", "Person", 2, 0),
                        new Rel(2, "own", R, null, 3, 0),
                        new ETyped(3, "B", "Dragon", 4, 0),
                        new Rel(4, "fire", R, null, 5, 0),
                        new ETyped(5, "C", "Dragon", 0, 0)
                )).build();
    }

    private static Query oneEntity() {
        return Query.Builder.instance().withName("q2").withOnt("Dragons")
                .withElements(Arrays.asList(
                        new Start(0, 1),
                        new ETyped(1, "H", "Horse", 0, 0)
                )).build();
    }

    private static Set<Integer> eNums(AsgQuery query) {
        return query.getElements().stream().map(AsgEBase::geteNum).collect(Collectors.toSet());
    }

    private static Set<Integer> eNums(Query query) {
        return query.getElements().stream().map(EBase::geteNum).collect(Collectors.toSet());
    }

    @Test
    public void testSecondQueryHasOnlyItsOwnElements() {
        QueryToAsgTransformer transformer = new QueryToAsgTransformer();

        AsgQuery first = transformer.transform(threeHops());
        Assert.assertEquals(eNums(threeHops()), eNums(first));

        AsgQuery second = transformer.transform(oneEntity());
        Assert.assertEquals(eNums(oneEntity()), eNums(second));
        List<String> types = second.getElements().stream()
                .map(AsgEBase::geteBase)
                .filter(e -> e instanceof ETyped)
                .map(e -> ((ETyped) e).geteType())
                .collect(Collectors.toList());
        Assert.assertEquals(Arrays.asList("Horse"), types);
    }

    @Test
    public void testLaterQueryDoesNotChangeEarlierResult() {
        QueryToAsgTransformer transformer = new QueryToAsgTransformer();

        AsgQuery first = transformer.transform(threeHops());
        transformer.transform(oneEntity());

        Assert.assertEquals(eNums(threeHops()), eNums(first));
        Assert.assertTrue(first.getElements().stream().allMatch(e -> e.geteBase() instanceof Start
                || first.getOrigin().getElements().contains(e.geteBase())));
    }
    //region Q20: a cycle is reported, not a StackOverflowError

    private static Query cycle(EBase... elements) {
        return Query.Builder.instance().withName("cycle").withOnt("Dragons").withElements(Arrays.asList(elements)).build();
    }

    private static String cycleMessage(Query query) {
        try {
            new QueryToAsgTransformer().transform(query);
            Assert.fail("expected the cycle to be reported");
            return null;
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().startsWith(QueryToAsgTransformer.CYCLE));
            return e.getMessage();
        }
    }

    @Test
    public void testNextBackToAnEarlierEntityIsReportedAsACycle() {
        // docs/spec/v1/rules.md rule 3: A -Know-> B -Know-> back to A
        String message = cycleMessage(cycle(
                new Start(0, 1),
                new ETyped(1, "A", "Person", 2, 0),
                new Rel(2, "Know", R, null, 3, 0),
                new ETyped(3, "B", "Person", 4, 0),
                new Rel(4, "Know", R, null, 1, 0)));
        Assert.assertTrue(message, message.contains("element 1 is reached again on the path 0 -> 1 -> 2 -> 3 -> 4 -> 1"));
    }

    @Test
    public void testElementPointingToItselfIsReportedAsACycle() {
        String message = cycleMessage(cycle(
                new Start(0, 1),
                new ETyped(1, "A", "Person", 1, 0)));
        Assert.assertTrue(message, message.contains("path 0 -> 1 -> 1"));
    }

    @Test
    public void testCycleThroughAQuantBranchIsReported() {
        String message = cycleMessage(cycle(
                new Start(0, 1),
                new ETyped(1, "A", "Person", 2, 0),
                new Quant1(2, QuantType.all, Arrays.asList(3, 5), 0),
                new Rel(3, "Own", R, null, 4, 0),
                new ETyped(4, "D", "Dragon", 0, 0),
                new Rel(5, "Know", R, null, 1, 0)));
        Assert.assertTrue(message, message.contains("element 1 is reached again on the path 0 -> 1 -> 2 -> 5 -> 1"));
    }

    @Test
    public void testCycleIsReportedByTheSupplierToo() {
        try {
            new AsgQuerySupplier(cycle(new Start(0, 1), new ETyped(1, "A", "Person", 1, 0))).get();
            Assert.fail("expected the cycle to be reported");
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().startsWith(QueryToAsgTransformer.CYCLE));
        }
    }

    @Test
    public void testTransformerIsUsableAfterACycle() {
        QueryToAsgTransformer transformer = new QueryToAsgTransformer();
        try {
            transformer.transform(cycle(new Start(0, 1), new ETyped(1, "A", "Person", 1, 0)));
            Assert.fail("expected the cycle to be reported");
        } catch (IllegalArgumentException expected) {
            // the next query is built from scratch
        }
        Assert.assertEquals(eNums(threeHops()), eNums(transformer.transform(threeHops())));
    }

    //endregion
}
