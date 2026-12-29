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
    private static final AggregateValue.Stored DATES = dates(ElasticIndexProviderMappingFactory.DATE_FORMAT);

    private static AggregateValue.Stored dates(String format) {
        return new AggregateValue.Stored(DateFormatter.forPattern(format), false);
    }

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
        assertEquals("2020-01-01T00:00:00.000Z", AggregateValue.of("2020", "date", dates("yyyy")));
        assertEquals("2020-01-31T00:00:00.000Z", AggregateValue.of("20200131", "date", dates("yyyyMMdd")));
        assertEquals("1970-01-02T00:00:00.000Z", AggregateValue.of(86400, "date", dates("epoch_second")));
        assertEquals("2020", AggregateValue.of("2020", "date", null));
    }

    @Test
    public void testAFractionOrATooLargeNumberIsNotCutToAWholeOne() {
        assertEquals(1.2, AggregateValue.of(1.2, "int", null));
        assertEquals("9223372036854775808", AggregateValue.of("9223372036854775808", "long", null));
        assertEquals("a whole number written as a decimal", 3L, AggregateValue.of(3.0, "int", null));
    }

    @Test
    public void testANumberIsReadAsItsIndexReadsIt() {
        AggregateValue.Stored whole = new AggregateValue.Stored(null, true);
        assertEquals("the index holds whole numbers only", 1L, AggregateValue.of(1.9, "int", whole));
        assertEquals(-1L, AggregateValue.of("-1.9", "long", whole));
        assertEquals("not written out as a whole number of 50,000,001 digits", "1e50000000", AggregateValue.of("1e50000000", "int", whole));
        assertNull("an empty text is no number", AggregateValue.of("", "int", null));
        assertNull(AggregateValue.of(Arrays.asList("", null), "double", null));
        assertNull(AggregateValue.of("", "float", null));
        assertEquals("", AggregateValue.of("", "string", null));
        assertEquals(12L, AggregateValue.of(" 12 ", "int", null));
        assertEquals("a date in milliseconds, written as a decimal", "2009-02-13T23:31:30.000Z",
                AggregateValue.of(1.23456789E12, "date", DATES));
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
        assertEquals("an array in an array is indexed as its values", "a",
                AggregateValue.of(Collections.singletonList(Collections.singletonList("a")), "string", null));
        assertNull(AggregateValue.of(Collections.singletonList(Collections.singletonList(null)), "string", null));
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

    @Test
    public void testDatesCompareAsMoments() {
        String[] dates = {"-0002-01-01T00:00:00.000Z", "-0001-01-01T00:00:00.000Z", "2020-01-01T00:00:00.000Z", "+10000-01-01T00:00:00.000Z"};
        for (int i = 1; i < dates.length; i++) {
            assertTrue(dates[i], AggregateValue.compare(AggregateValue.moment(dates[i - 1]), AggregateValue.moment(dates[i])) < 0);
        }
        assertEquals("a date that stays as stored", "1 March 1990", AggregateValue.moment("1 March 1990"));
        assertNull(AggregateValue.moment(null));
    }
}
