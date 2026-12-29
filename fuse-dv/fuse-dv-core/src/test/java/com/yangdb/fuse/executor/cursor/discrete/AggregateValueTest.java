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

import com.yangdb.fuse.executor.opensearch.ElasticIndexProviderMappingFactory;
import org.junit.Test;
import org.opensearch.common.time.DateFormatter;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class AggregateValueTest {
    private static final DateFormatter DATES = DateFormatter.forPattern(ElasticIndexProviderMappingFactory.DATE_FORMAT);

    @Test
    public void testTheThreeStoredFormsOfADateAreOneIsoValueInUtc() {
        String expected = "1990-03-01T10:00:00.000Z";
        assertEquals(expected, AggregateValue.of("1990-03-01 10:00:00.000", "date", DATES));
        assertEquals(expected, AggregateValue.of("1990-03-01T12:00:00+02:00", "date", DATES));
        assertEquals(expected, AggregateValue.of(java.time.Instant.parse(expected).toEpochMilli(), "date", DATES));
        assertEquals("1990-03-01T00:00:00.000Z", AggregateValue.of("1990-03-01", "date", DATES));
        assertEquals("a format of another index stays as stored", "1 March 1990", AggregateValue.of("1 March 1990", "date", DATES));
    }

    @Test
    public void testADateIsReadInTheFormatOfItsIndexAndStaysAsStoredWithoutOne() {
        assertEquals("2020-01-01T00:00:00.000Z", AggregateValue.of("2020", "date", DateFormatter.forPattern("yyyy")));
        assertEquals("2020-01-31T00:00:00.000Z", AggregateValue.of("20200131", "date", DateFormatter.forPattern("yyyyMMdd")));
        assertEquals("1970-01-02T00:00:00.000Z", AggregateValue.of(86400, "date", DateFormatter.forPattern("epoch_second")));
        assertEquals("2020", AggregateValue.of("2020", "date", null));
    }

    @Test
    public void testAFractionOrATooLargeNumberIsNotCutToAWholeOne() {
        assertEquals(1.2, AggregateValue.of(1.2, "int", null));
        assertEquals("9223372036854775808", AggregateValue.of("9223372036854775808", "long", null));
        assertEquals("a whole number written as a decimal", 3L, AggregateValue.of(3.0, "int", null));
    }

    @Test
    public void testNumbersWrittenAsTextAreTheirNumber() {
        assertEquals(12L, AggregateValue.of("12", "int", null));
        assertEquals(12L, AggregateValue.of(12, "long", null));
        assertEquals("not rounded through a double", 9007199254740993L, AggregateValue.of(9007199254740993L, "long", null));
        assertEquals("as the index holds a float", 0.1f, AggregateValue.of(0.10000000149, "float", null));
        assertEquals(0.1, AggregateValue.of("0.1", "double", null));
        assertEquals("text in a number stays as stored", "n/a", AggregateValue.of("n/a", "int", null));
        assertEquals("12", AggregateValue.of(12, "string", null));
        assertEquals("a type without a rule", 3, AggregateValue.of(3, "Gender", null));
        assertEquals(true, AggregateValue.of(true, null, null));
    }

    @Test
    public void testAnArrayOfOneValueIsThatValueAndAnyOtherIsOneKey() {
        assertEquals("a", AggregateValue.of(Collections.singletonList("a"), "string", null));
        assertEquals(1L, AggregateValue.of(Arrays.asList(1, "1", null), "int", null));
        assertEquals(Arrays.asList("a", "b"), AggregateValue.of(Arrays.asList("a", "b"), "string", null));
        assertNull(AggregateValue.of(Collections.emptyList(), "string", null));
        assertNull(AggregateValue.of(Collections.singletonList(null), "string", null));
        assertNull(AggregateValue.of(null, "string", null));
    }

    @Test
    public void testAPointIsNotAnArrayOfEqualValues() {
        assertEquals(Arrays.asList(5.0, 5.0), AggregateValue.of(Arrays.asList(5.0, 5.0), "geo", null));
        assertEquals(Arrays.asList(1.0, 1.0), AggregateValue.of(Arrays.asList(1.0, 1.0), "knn_vector(2)", null));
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
