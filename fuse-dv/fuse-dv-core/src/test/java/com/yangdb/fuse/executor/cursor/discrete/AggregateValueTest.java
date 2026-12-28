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

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class AggregateValueTest {
    @Test
    public void testTheThreeStoredFormsOfADateAreOneIsoValueInUtc() {
        String expected = "1990-03-01T10:00:00.000Z";
        assertEquals(expected, AggregateValue.of("1990-03-01 10:00:00.000", "date"));
        assertEquals(expected, AggregateValue.of("1990-03-01T12:00:00+02:00", "date"));
        assertEquals(expected, AggregateValue.of(java.time.Instant.parse(expected).toEpochMilli(), "date"));
        assertEquals("1990-03-01T00:00:00.000Z", AggregateValue.of("1990-03-01", "date"));
        assertEquals("a format of another index stays as stored", "1 March 1990", AggregateValue.of("1 March 1990", "date"));
    }

    @Test
    public void testNumbersWrittenAsTextAreTheirNumber() {
        assertEquals(12L, AggregateValue.of("12", "int"));
        assertEquals(12L, AggregateValue.of(12, "long"));
        assertEquals("not rounded through a double", 9007199254740993L, AggregateValue.of(9007199254740993L, "long"));
        assertEquals("as the index holds a float", 0.1f, AggregateValue.of(0.10000000149, "float"));
        assertEquals(0.1, AggregateValue.of("0.1", "double"));
        assertEquals("text in a number stays as stored", "n/a", AggregateValue.of("n/a", "int"));
        assertEquals("12", AggregateValue.of(12, "string"));
        assertEquals("a type without a rule", 3, AggregateValue.of(3, "Gender"));
        assertEquals(true, AggregateValue.of(true, null));
    }

    @Test
    public void testAnArrayOfOneValueIsThatValueAndAnyOtherIsOneKey() {
        assertEquals("a", AggregateValue.of(Collections.singletonList("a"), "string"));
        assertEquals(1L, AggregateValue.of(Arrays.asList(1, "1", null), "int"));
        assertEquals(Arrays.asList("a", "b"), AggregateValue.of(Arrays.asList("a", "b"), "string"));
        assertNull(AggregateValue.of(Collections.emptyList(), "string"));
        assertNull(AggregateValue.of(Collections.singletonList(null), "string"));
        assertNull(AggregateValue.of(null, "string"));
    }

    @Test
    public void testAPointIsNotAnArrayOfEqualValues() {
        assertEquals(Arrays.asList(5.0, 5.0), AggregateValue.of(Arrays.asList(5.0, 5.0), "geo"));
        assertEquals(Arrays.asList(1.0, 1.0), AggregateValue.of(Arrays.asList(1.0, 1.0), "knn_vector(2)"));
    }

    @Test
    public void testNumbersCompareByValueAndMixedClassesHaveOneOrder() {
        assertTrue(AggregateValue.compare(9L, 10L) < 0);
        assertTrue(AggregateValue.compare(2, 1.5) > 0);
        assertTrue(AggregateValue.compare("10", "9") < 0);
        assertTrue(AggregateValue.compare(100L, "1") < 0);
        assertTrue(AggregateValue.compare("1", 100L) > 0);
        assertEquals(0, AggregateValue.compare("a", "a"));
    }
}
