package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/** F18: the sum, avg, min and max of the values {@link AggregateValue} makes */
public class AggregateMeasureTest {
    private static Object of(Function function, String type, Object... values) {
        AggregateMeasure measure = new AggregateMeasure(new Column("m", function, false, "d", "p"), type);
        for (Object value : values) {
            measure.add(value);
        }
        return measure.result();
    }

    private static void assertRefused(String message, Function function, String type, Object... values) {
        try {
            of(function, type, values);
            fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            assertTrue("HTTP 422", e.getError() instanceof FuseError.Unprocessable);
            assertEquals(function + "(d.p): " + message, e.getError().getErrorDescription());
        }
    }

    @Test
    public void testASumOfWholeNumbersIsWholeAndAnAvgIsADecimal() {
        assertEquals(3L, of(Function.sum, "int", 1L, null, 2L));
        assertEquals(1.5, of(Function.avg, "long", 1L, null, 2L));
        assertEquals(3.0, of(Function.sum, "double", 1.0, 2.0));
        assertEquals("the ontology says whole, the index holds a fraction", 3.5, of(Function.sum, "int", 1L, 2.5));
    }

    @Test
    public void testOfNoValueASumIsZeroAndTheOthersAreNull() {
        assertEquals(0L, of(Function.sum, "int", (Object) null));
        assertEquals(0.0, of(Function.sum, "float"));
        for (Function function : Arrays.asList(Function.avg, Function.min, Function.max)) {
            assertNull(of(function, "int"));
        }
        assertNull(of(Function.min, "date"));
    }

    @Test
    public void testASumDoesNotDependOnTheOrderOfTheValues() {
        assertEquals(1.0, of(Function.sum, "double", 1e100, 1.0, -1e100));
        assertEquals(1.0, of(Function.sum, "double", 1e100, -1e100, 1.0));
        assertEquals("past 64 bits on the way", Long.MAX_VALUE, of(Function.sum, "long", Long.MAX_VALUE, 1L, -1L));
        assertEquals("past a double on the way", Double.MAX_VALUE, of(Function.sum, "double", Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE));
        assertEquals("a float is the number its 32 bits hold", (double) 0.1f, of(Function.sum, "float", 0.1f));
    }

    @Test
    public void testASumOutsideItsRangeIsRefusedAndItsAvgIsNot() {
        assertEquals(Long.MIN_VALUE, of(Function.sum, "long", Long.MIN_VALUE, 0L));
        assertRefused("the sum is outside the range of a 64-bit whole number: narrow the pattern with a WHERE, or use avg",
                Function.sum, "long", Long.MAX_VALUE, 1L);
        assertRefused("the sum is outside the range of a double: narrow the pattern with a WHERE, or use avg",
                Function.sum, "double", Double.MAX_VALUE, Double.MAX_VALUE);
        assertRefused("the sum is outside the range of a 64-bit whole number: narrow the pattern with a WHERE, or use avg",
                Function.sum, "long", new java.math.BigInteger("18446744073709551615"));
        assertEquals(9.223372036854775807E18, of(Function.avg, "long", Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(Double.MAX_VALUE, of(Function.avg, "double", Double.MAX_VALUE, Double.MAX_VALUE));
    }

    @Test
    public void testTheSmallestAndTheLargestKeepTheirType() {
        assertEquals(9L, of(Function.min, "int", 10L, 9L, null, 100L));
        assertEquals(100L, of(Function.max, "int", 10L, 9L, null, 100L));
        assertEquals("not rounded through a double", 9007199254740993L, of(Function.max, "long", 9007199254740992L, 9007199254740993L));
        assertEquals(0.1f, of(Function.min, "float", 0.2f, 0.1f));
    }

    @Test
    public void testDatesAreComparedAsMomentsNotAsText() {
        assertEquals("+10000-01-01T00:00:00.000Z", of(Function.max, "date", "9999-12-31T00:00:00.000Z", "+10000-01-01T00:00:00.000Z"));
        assertEquals("-0002-01-01T00:00:00.000Z", of(Function.min, "date", "-0001-01-01T00:00:00.000Z", "-0002-01-01T00:00:00.000Z"));
    }

    @Test
    public void testAValueThatIsNoNumberDateOrSingleValueIsRefused() {
        assertRefused("a document holds 'n/a', and it needs a number", Function.sum, "int", 1L, "n/a");
        assertRefused("a document holds 'Infinity', and it needs a number", Function.max, "float", Float.POSITIVE_INFINITY);
        assertRefused("a document holds several values of the property, and it needs one", Function.avg, "int", Arrays.asList(1L, 2L));
        assertRefused("a document holds several values of the property, and it needs one", Function.min, "date", Collections.nCopies(2, "x"));
        assertRefused("a document holds '1 March 1990', and it needs a date in milliseconds, in the format of the index, and one format if the pattern reads "
                + "several indices", Function.min, "date", "1 March 1990");
        assertRefused("a document holds '2020-01-01T00:00:00.000000001Z', and it needs a date in milliseconds, in the format of the index, and "
                + "one format if the pattern reads several indices", Function.max, "date", "2020-01-01T00:00:00.000000001Z");
    }
}
