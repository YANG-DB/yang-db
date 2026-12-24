package com.yangdb.fuse.model.query;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanCodec;
import com.yangdb.fuse.model.query.aggregation.Agg;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.CountConstraintOp;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.agg;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/**
 * Q60: a query is saved as the JSON of its ASG, so every element kind the ASG can hold must read back from its JSON.
 */
public class EBaseReadBackTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void testEveryElementTypeReadsBackAsItsOwnClass() throws Exception {
        List<String> failed = new ArrayList<>();
        for (JsonSubTypes.Type type : EBase.class.getAnnotation(JsonSubTypes.class).value()) {
            try {
                EBase read = mapper.readValue("{\"type\":\"" + type.name() + "\",\"eNum\":7}", EBase.class);
                assertEquals(type.value(), read.getClass());
                assertEquals(7, read.geteNum());
            } catch (Exception e) {
                failed.add(type.name() + ": " + e.getMessage());
            }
        }
        assertEquals(Collections.emptyList(), failed);
    }

    @Test
    public void testAsgWithAnAggReadsBackWithEveryAggField() throws Exception {
        AsgQuery query = AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, "Person", "A"))
                .next(agg(2, Constraint.of(CountConstraintOp.ge, 5), "count(own)"))
                .next(rel(3, "own", Rel.Direction.R))
                .next(typed(4, "Dragon", "B"))
                .build();
        Agg written = AsgQueryUtil.<Agg>element(query, 2).get().geteBase();
        written.setATag("A");
        written.setPer(new String[]{"A", "B"});
        written.setB(9);

        AsgQuery restored = PlanCodec.relink(mapper.readValue(mapper.writeValueAsString(query), AsgQuery.class));

        assertSameAgg(written, AsgQueryUtil.<Agg>element(restored, 2).get().geteBase());
        assertEquals(Arrays.asList(0, 1, 2, 3, 4), new ArrayList<>(AsgQueryUtil.eNums(restored)));
    }

    @Test
    public void testAnAggCopiedUnderAnotherNumberStaysAnAgg() {
        Agg written = new Agg(2, "count(own)", Constraint.of(CountConstraintOp.ge, 5), 3);
        written.setATag("A");
        written.setPer(new String[]{"A", "B"});
        written.setB(9);

        assertSameAgg(written, written.clone());
        Agg renumbered = written.clone(12);
        assertEquals(12, renumbered.geteNum());
        assertSameAgg(written, renumbered);
    }

    private static void assertSameAgg(Agg written, Agg read) {
        assertEquals("count(own)", read.geteTag());
        assertEquals("A", read.getATag());
        assertEquals(CountConstraintOp.ge, read.getCon().getCountOp());
        assertEquals(5, read.getCon().getExpr());
        assertArrayEquals(new String[]{"A", "B"}, read.getPer());
        assertEquals(9, read.getB());
        assertEquals(written.getNext(), read.getNext());
    }
}
