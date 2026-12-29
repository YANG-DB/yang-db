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

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.Collection;

/**
 * F18: the sum, avg, min or max of one property over the matches of one group. A match without a value is left out, as
 * in Cypher: of no value at all the sum is 0 and the others are null. Numbers are added exactly and rounded once, at the
 * end, so the result doesn't depend on the order of the matches.
 */
final class AggregateMeasure {
    /** @param type the ontology type of the column's property */
    AggregateMeasure(Column column, String type) {
        this.column = column;
        this.date = "DATE".equalsIgnoreCase(type);
        this.whole = isWhole(type);
    }

    static boolean isWhole(String type) {
        return "INT".equalsIgnoreCase(type) || "LONG".equalsIgnoreCase(type);
    }

    /** @param value a match's value, as {@link AggregateValue} makes it */
    void add(Object value) {
        if (value == null) {
            return;
        }
        values++;
        if (date) {
            Instant instant = instant(value);
            if (best == null || better(instant.compareTo((Instant) best))) {
                best = instant;
            }
            return;
        }
        if (!(value instanceof Number) || !Double.isFinite(((Number) value).doubleValue())) {
            throw refused(value, "a number");
        }
        if (column.getFunction() == Function.sum || column.getFunction() == Function.avg) {
            boolean decimal = value instanceof Double || value instanceof Float;
            whole &= !decimal;
            // a decimal as the exact number it holds, which is what OpenSearch adds
            sum = sum.add(decimal ? new BigDecimal(((Number) value).doubleValue()) : new BigDecimal(value.toString()));
        } else if (best == null || better(AggregateValue.compare(value, best))) {
            best = value;
        }
    }

    Object result() {
        switch (column.getFunction()) {
            case sum:
            case avg:
                return total(column, sum, values, whole);
            default:
                return best instanceof Instant ? AggregateValue.date((Instant) best) : best;
        }
    }

    /**
     * the sum or avg of {@code values} values that add up to exactly {@code sum}
     *
     * @param whole they are whole numbers, and then so is their sum; an avg is always a decimal
     */
    static Object total(Column column, BigDecimal sum, long values, boolean whole) {
        if (column.getFunction() == Function.avg) {
            return values == 0 ? null : (Object) sum.divide(BigDecimal.valueOf(values), MathContext.DECIMAL128).doubleValue();
        }
        if (whole && sum.toBigInteger().bitLength() < Long.SIZE) {
            return sum.longValueExact();
        }
        if (whole || Double.isInfinite(sum.doubleValue())) {
            throw refusal(column, "the sum is outside the range of a " + (whole ? "64-bit whole number" : "double")
                    + ": narrow the pattern with a WHERE, or use avg");
        }
        return sum.doubleValue();
    }

    private boolean better(int comparedToBest) {
        return column.getFunction() == Function.min ? comparedToBest < 0 : comparedToBest > 0;
    }

    private Instant instant(Object value) {
        Object moment = AggregateValue.moment(value);
        // a date_nanos field holds more than the answer shows
        if (!(moment instanceof Instant) || ((Instant) moment).getNano() % 1_000_000 != 0) {
            throw refused(value, "a date in milliseconds, in the format of the index, and one format if the pattern reads several indices");
        }
        return (Instant) moment;
    }

    private FuseError.FuseErrorException refused(Object value, String needed) {
        return refusal(column, value instanceof Collection ? "a document holds several values of the property, and it needs one"
                : "a document holds '" + value + "', and it needs " + needed);
    }

    /** the query is valid, the data has no answer for it: 422 */
    private static FuseError.FuseErrorException refusal(Column column, String why) {
        String text = column.getFunction() + "(" + column.getTag() + "." + column.getProperty() + "): " + why;
        return new FuseError.FuseErrorException(text, new FuseError.Unprocessable("Aggregate without an answer", text));
    }

    //region Fields
    private final Column column;
    private final boolean date;
    /** so far, each value is a whole number */
    private boolean whole;
    private long values;
    private BigDecimal sum = BigDecimal.ZERO;
    /** the smallest or largest so far: an {@link Instant} for a date */
    private Object best;
    //endregion
}
