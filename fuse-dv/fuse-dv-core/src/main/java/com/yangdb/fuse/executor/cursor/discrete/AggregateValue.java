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
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * F18: the value of a property as a grouping key: values the index holds as one are one key, however the document
 * writes them ({@code "12"} and {@code 12} in a number, the formats of a date field). A date is ISO 8601 in UTC.
 */
final class AggregateValue {
    /** always with milliseconds, so the text sorts as the dates do */
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSX").withZone(ZoneOffset.UTC);

    private AggregateValue() {
    }

    /**
     * @param stored a property's value in its document
     * @param type   its ontology type; a value that doesn't fit the type stays as stored
     * @param dates  how the index writes the property's dates; null when that isn't known, and they stay as stored
     */
    static Object of(Object stored, String type, DateFormatter dates) {
        if (!(stored instanceof Collection) || OntologyPrimitiveType.GEO.name().equalsIgnoreCase(type)
                || ElasticIndexProviderMappingFactory.isVectorType(type)) {
            return stored == null ? null : single(stored, type, dates);
        }
        // an array of one value, or of equal ones, is that value; any other is one key
        List<Object> values = ((Collection<?>) stored).stream().filter(Objects::nonNull).map(value -> single(value, type, dates))
                .collect(Collectors.toList());
        return values.isEmpty() ? null : new HashSet<>(values).size() == 1 ? values.get(0) : values;
    }

    private static Object single(Object stored, String type, DateFormatter dates) {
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
                    return new BigDecimal(stored.toString()).longValueExact(); // 1.2 in a field the ontology calls a whole number stays 1.2
                case "FLOAT":
                    return new BigDecimal(stored.toString()).floatValue(); // as the index holds it
                case "DOUBLE":
                    return new BigDecimal(stored.toString()).doubleValue();
                case "DATE":
                    return dates == null ? stored : ISO.format(DateFormatters.from(dates.parse(stored.toString())));
                default:
                    return stored;
            }
        } catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException e) {
            return stored;
        }
    }

    /** an order over the values of a column: numbers by value, others within their class */
    static int compare(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) {
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
        }
        int byClass = kind(a).compareTo(kind(b));
        return byClass != 0 ? byClass : a.toString().compareTo(b.toString());
    }

    private static String kind(Object value) {
        return value instanceof Number ? "" : value.getClass().getName();
    }
}
