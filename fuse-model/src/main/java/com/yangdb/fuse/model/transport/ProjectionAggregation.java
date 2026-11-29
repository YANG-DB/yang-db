package com.yangdb.fuse.model.transport;

/*-
 * #%L
 * fuse-model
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

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/**
 * Aggregations over a query's saved (projected) results ({@code GET /fuse/query/{queryId}/projection/aggregate}).
 * <p>
 * One {@link Group} per query tag and element type found in the saved rows (an untyped tag can match several types).
 * Each group counts the rows the tag appears in and the distinct elements it matched; with a {@code field}, it also
 * lists the field's most frequent values and, for a numeric field, its statistics.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProjectionAggregation {
    private String queryId;
    private long total;
    private String field;
    private List<Group> groups = new ArrayList<>();

    public ProjectionAggregation() {
    }

    public ProjectionAggregation(String queryId, long total, String field) {
        this.queryId = queryId;
        this.total = total;
        this.field = field;
    }

    public String getQueryId() {
        return queryId;
    }

    /** the number of saved rows for the query */
    public long getTotal() {
        return total;
    }

    /** the property aggregated, if one was requested */
    public String getField() {
        return field;
    }

    public List<Group> getGroups() {
        return groups;
    }

    /** one tag of the query and one element type it matched */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Group {
        private String tag;
        private String type;
        private boolean relationship;
        private long rows;
        private long distinct;
        private List<Value> values;
        private Stats stats;

        public Group() {
        }

        public Group(String tag, String type, boolean relationship, long rows, long distinct) {
            this.tag = tag;
            this.type = type;
            this.relationship = relationship;
            this.rows = rows;
            this.distinct = distinct;
        }

        public String getTag() {
            return tag;
        }

        /** the entity or relationship type */
        public String getType() {
            return type;
        }

        public boolean isRelationship() {
            return relationship;
        }

        /** the number of saved rows in which the tag appears */
        public long getRows() {
            return rows;
        }

        /** the number of distinct elements the tag matched (approximate above 3,000: OpenSearch cardinality) */
        public long getDistinct() {
            return distinct;
        }

        /** the field's most frequent values, if a field was requested */
        public List<Value> getValues() {
            return values;
        }

        public Group withValues(List<Value> values) {
            this.values = values;
            return this;
        }

        /** count, min, max, avg and sum, if the field is numeric */
        public Stats getStats() {
            return stats;
        }

        public Group withStats(Stats stats) {
            this.stats = stats;
            return this;
        }
    }

    /** one value of the field: the rows it appears in and the distinct elements that have it */
    public static class Value {
        private Object value;
        private long rows;
        private long distinct;

        public Value() {
        }

        public Value(Object value, long rows, long distinct) {
            this.value = value;
            this.rows = rows;
            this.distinct = distinct;
        }

        public Object getValue() {
            return value;
        }

        public long getRows() {
            return rows;
        }

        public long getDistinct() {
            return distinct;
        }
    }

    public static class Stats {
        private long count;
        private double min;
        private double max;
        private double avg;
        private double sum;

        public Stats() {
        }

        public Stats(long count, double min, double max, double avg, double sum) {
            this.count = count;
            this.min = min;
            this.max = max;
            this.avg = avg;
            this.sum = sum;
        }

        public long getCount() {
            return count;
        }

        public double getMin() {
            return min;
        }

        public double getMax() {
            return max;
        }

        public double getAvg() {
            return avg;
        }

        public double getSum() {
            return sum;
        }
    }
}
