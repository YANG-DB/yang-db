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
import org.opensearch.search.DocValueFormat;
import org.opensearch.search.aggregations.metrics.InternalStats;
import org.opensearch.search.aggregations.metrics.Stats;

import java.util.Collections;

import static org.junit.Assert.*;

/** F18: the values OpenSearch groups by that documents may write in more than one way; the tables are in AggregatePushdownIT */
public class AggregatePushdownTest {
    @Test
    public void testATextThatIsANumberIsTheDocumentsTextOnlyWhenItIsReadBackTheSame() {
        for (String same : new String[]{"", "Ann", "12", "-3", "0", "0.1", "2.0", "1.10.2", "007", "1e", "+1", "NaN", "1.", "12345678901234567890"}) {
            assertTrue(same, AggregatePushdown.sameInDocument(same, "STRING"));
        }
        for (String other : new String[]{"1.10", "1e5", "-0", "-0.00", "1E+2", "0.10"}) {
            assertFalse(other, AggregatePushdown.sameInDocument(other, "TEXT"));
        }
    }

    @Test
    public void testAWholeNumberADoubleCanNotHoldMayBeWrittenAsADecimal() {
        assertTrue(AggregatePushdown.sameInDocument((1L << 53) - 1, "LONG"));
        assertFalse(AggregatePushdown.sameInDocument(1L << 53, "LONG"));
        assertFalse(AggregatePushdown.sameInDocument(Long.MIN_VALUE, "LONG"));
        assertTrue(AggregatePushdown.sameInDocument(3, "INT"));
    }

    @Test
    public void testDecimalsOfOneSignKeepTheirLeadingDigitsHoweverFarApart() {
        assertTrue("of no value", AggregatePushdown.sameLeadingDigits(stats(0, 0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)));
        assertTrue("zeros", AggregatePushdown.sameLeadingDigits(stats(3, 0, 0, 0)));
        assertTrue(AggregatePushdown.sameLeadingDigits(stats(1_000_000_000, 1e300, 1e-300, 1e300)));
        assertTrue(AggregatePushdown.sameLeadingDigits(stats(1_000_000_000, -1e300, -1e300, 0)));
    }

    @Test
    public void testDecimalsThatNearlyCancelOutDoNotKeepTheirLeadingDigits() {
        assertTrue("2 million in all, next to 2", AggregatePushdown.sameLeadingDigits(stats(2, 2, -999_998, 1_000_000)));
        assertFalse("and next to 1", AggregatePushdown.sameLeadingDigits(stats(2, 1, -999_999, 1_000_000)));
        assertFalse(AggregatePushdown.sameLeadingDigits(stats(2, 0, -0.1, 0.1)));
    }

    @Test
    public void testASumOfDecimalsPastTheRangeOfADoubleIsNotOpenSearchs() {
        for (double sum : new double[]{Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN}) {
            assertFalse("" + sum, AggregatePushdown.sameLeadingDigits(stats(2, sum, 1e308, 1e308)));
            assertFalse("" + sum, AggregatePushdown.sameLeadingDigits(stats(3, sum, -1e308, 1e308)));
        }
        assertFalse("the magnitude passes it", AggregatePushdown.sameLeadingDigits(stats(3, 1e308, -1e308, 1e308)));
    }

    private static Stats stats(long count, double sum, double min, double max) {
        return new InternalStats("stats", count, sum, min, max, DocValueFormat.RAW, Collections.emptyMap());
    }

    @Test
    public void testADateFormatThatReadsADecimalNumberIsFound() {
        assertTrue(AggregatePushdown.readsDecimals("yyyy.MM"));
        assertTrue(AggregatePushdown.readsDecimals("yyyy-MM-dd||yyyy.MM"));
        for (String format : new String[]{"null", "epoch_millis||strict_date_optional_time||yyyy-MM-dd HH:mm:ss.SSS", "yyyyMMdd"}) {
            assertFalse(format, AggregatePushdown.readsDecimals(format));
        }
    }

    @Test
    public void testTheTwoZerosOfADecimalAreOneKeyInTheFold() {
        assertFalse(AggregatePushdown.sameInDocument(-0.0, "DOUBLE"));
        assertTrue(AggregatePushdown.sameInDocument(0.0, "DOUBLE"));
        assertTrue(AggregatePushdown.sameInDocument(null, "DOUBLE"));
        assertTrue(AggregatePushdown.sameInDocument(1577923200000L, "DATE"));
    }
}
