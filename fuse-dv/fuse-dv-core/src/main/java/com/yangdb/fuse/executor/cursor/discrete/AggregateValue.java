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
import com.yangdb.fuse.model.ontology.Ontology.OntologyPrimitiveType;
import org.opensearch.common.time.DateFormatter;
import org.opensearch.common.time.DateFormatters;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * F18: the value of a property as a grouping key: values the index holds as one are one key, however the document
 * writes them ({@code "12"} and {@code 12} in a number, the formats of a date field). A date is ISO 8601 in UTC.
 */
final class AggregateValue {
    /** always with milliseconds, so the text sorts as the dates do */
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSX").withZone(ZoneOffset.UTC);

    /**
     * how the indices hold a property; there is none for a {@code float} or {@code half_float} field
     *
     * @param dates how they write its dates; null when it is no date, or not known
     * @param whole they hold whole numbers only, so a fraction in a document is cut off
     */
    record Stored(DateFormatter dates, boolean whole) {
    }

    private AggregateValue() {
    }

    /**
     * @param stored a property's value in its document
     * @param type   its ontology type; a value that doesn't fit the type stays as stored
     * @param index  how the indices hold the property; null when that isn't known: dates and fractions stay as stored, and
     *               a float is rounded to 32 bits
     */
    static Object of(Object stored, String type, Stored index) {
        if (!(stored instanceof Collection) || OntologyPrimitiveType.GEO.name().equalsIgnoreCase(type)
                || ElasticIndexProviderMappingFactory.isVectorType(type)) {
            return stored == null ? null : single(stored, type, index);
        }
        // an array of one value, or of equal ones, is that value; any other is one key
        List<Object> values = flat(stored).map(value -> single(value, type, index))
                .filter(Objects::nonNull).collect(Collectors.toList());
        return values.isEmpty() ? null : new HashSet<>(values).size() == 1 ? values.get(0) : values;
    }

    /** the values of an array, those of an array in it too, as OpenSearch indexes them */
    private static Stream<?> flat(Object stored) {
        return stored instanceof Collection ? ((Collection<?>) stored).stream().flatMap(AggregateValue::flat) : Stream.ofNullable(stored);
    }

    /** a date as a key */
    static String date(TemporalAccessor instant) {
        return ISO.format(instant);
    }

    /** the moment a date's text names, because the texts of years before 0 or after 9999 don't sort as the dates do; any other value as it is */
    static Object moment(Object value) {
        try {
            return value instanceof String ? Instant.parse((String) value) : value;
        } catch (DateTimeParseException e) {
            return value;
        }
    }

    private static Object single(Object stored, String type, Stored index) {
        if (type == null || !(stored instanceof String || stored instanceof Number || stored instanceof Boolean)) {
            return stored;
        }
        try {
            switch (type.toUpperCase()) {
                case "STRING":
                case "TEXT":
                    return stored.toString();
                case "INT":
                case "LONG":
                    if ("".equals(stored)) {
                        return null;
                    }
                    // 1.2 in a field the ontology calls a whole number stays 1.2, unless the index cuts it to 1
                    BigDecimal number = number(stored);
                    if (number.precision() - (long) number.scale() > 19) {
                        return stored; // no long: 1e50000000 would take seconds to write out
                    }
                    return (index != null && index.whole() ? new BigDecimal(number.toBigInteger()) : number).longValueExact();
                case "FLOAT":
                case "DOUBLE":
                    if ("".equals(stored)) {
                        return null;
                    }
                    // as a float field holds it, but a hand-written mapping may hold it in 64 bits
                    boolean rounded = index == null && "FLOAT".equalsIgnoreCase(type);
                    return rounded ? (Object) number(stored).floatValue() : (Object) number(stored).doubleValue();
                case "DATE":
                    return index == null || index.dates() == null ? stored : date(DateFormatters.from(index.dates().parse(
                            stored instanceof Number ? new BigDecimal(stored.toString()).toPlainString() : stored.toString())));
                default:
                    return stored;
            }
        } catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException e) {
            return stored;
        }
    }

    /** a number as OpenSearch reads it: an empty text is none (the callers' check), and " 12 " is 12 */
    private static BigDecimal number(Object stored) {
        try {
            return new BigDecimal(stored.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.valueOf(Double.parseDouble(stored.toString()));
        }
    }

    /** an order over the values of a column: numbers and moments by value, others within their class */
    static int compare(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) {
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
        }
        if (a instanceof Instant && b instanceof Instant) {
            return ((Instant) a).compareTo((Instant) b);
        }
        int byClass = kind(a).compareTo(kind(b));
        return byClass != 0 ? byClass : a.toString().compareTo(b.toString());
    }

    private static String kind(Object value) {
        return value instanceof Number ? "" : value.getClass().getName();
    }
}
