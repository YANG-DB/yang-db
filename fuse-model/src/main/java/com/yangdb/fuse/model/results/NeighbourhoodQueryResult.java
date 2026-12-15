package com.yangdb.fuse.model.results;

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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * F29: the page of a {@code neighbourhood} cursor: a search restricted to the nodes a traversal reached.
 * <pre>
 * {"resultType": "neighbourhood", "tag": "d", "type": "Dragon", "reached": 7, "total": 1,
 *  "hits": [{"id": "1", "score": 2.3, "properties": {"name": "Evert Vermithrax"}}],
 *  "aggregation": {"field": "color", "values": [{"value": "BLUE", "count": 1}]}}
 * </pre>
 * {@code reached} is the number of distinct nodes in the filter; {@code total} the neighbourhood's nodes that match
 * the search. The whole answer is in the cursor's first page.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "resultType")
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"resultType", "queryId", "cursorId", "timestamp", "tag", "type", "reached", "total", "hits", "aggregation"})
public class NeighbourhoodQueryResult extends QueryResultBase {
    public static final String RESULT_TYPE = "neighbourhood";

    public NeighbourhoodQueryResult() {
        this.hits = new ArrayList<>();
    }

    @JsonIgnore
    @Override
    public int getSize() {
        return hits.size();
    }

    /** written as a plain property too (as SubgraphQueryResult does): a page's data is serialized as an Object */
    public String getResultType() {
        return RESULT_TYPE;
    }

    public String getTag() {
        return tag;
    }

    public void setTag(String tag) {
        this.tag = tag;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public long getReached() {
        return reached;
    }

    public void setReached(long reached) {
        this.reached = reached;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public List<Hit> getHits() {
        return hits;
    }

    public void setHits(List<Hit> hits) {
        this.hits = hits;
    }

    public Aggregation getAggregation() {
        return aggregation;
    }

    public void setAggregation(Aggregation aggregation) {
        this.aggregation = aggregation;
    }

    /** a node of the neighbourhood that matched: its id, score (null when unscored) and document fields */
    @JsonPropertyOrder({"id", "score", "properties"})
    public static class Hit {
        public Hit() {
            this.properties = new LinkedHashMap<>();
        }

        public Hit(String id, Float score, Map<String, Object> properties) {
            this.id = id;
            this.score = score;
            this.properties = properties == null ? new LinkedHashMap<>() : properties;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public Float getScore() {
            return score;
        }

        public void setScore(Float score) {
            this.score = score;
        }

        public Map<String, Object> getProperties() {
            return properties;
        }

        public void setProperties(Map<String, Object> properties) {
            this.properties = properties;
        }

        private String id;
        private Float score;
        private Map<String, Object> properties;
    }

    /** the most frequent values of a field over the matches, and for a number field its stats */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"field", "values", "stats"})
    public static class Aggregation {
        public Aggregation() {
            this.values = new ArrayList<>();
        }

        public Aggregation(String field) {
            this();
            this.field = field;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public List<Value> getValues() {
            return values;
        }

        public void setValues(List<Value> values) {
            this.values = values;
        }

        public Stats getStats() {
            return stats;
        }

        public void setStats(Stats stats) {
            this.stats = stats;
        }

        private String field;
        private List<Value> values;
        private Stats stats;
    }

    public static class Value {
        public Value() {
        }

        public Value(Object value, long count) {
            this.value = value;
            this.count = count;
        }

        public Object getValue() {
            return value;
        }

        public void setValue(Object value) {
            this.value = value;
        }

        public long getCount() {
            return count;
        }

        public void setCount(long count) {
            this.count = count;
        }

        private Object value;
        private long count;
    }

    @JsonPropertyOrder({"count", "min", "max", "avg", "sum"})
    public static class Stats {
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

        public void setCount(long count) {
            this.count = count;
        }

        public double getMin() {
            return min;
        }

        public void setMin(double min) {
            this.min = min;
        }

        public double getMax() {
            return max;
        }

        public void setMax(double max) {
            this.max = max;
        }

        public double getAvg() {
            return avg;
        }

        public void setAvg(double avg) {
            this.avg = avg;
        }

        public double getSum() {
            return sum;
        }

        public void setSum(double sum) {
            this.sum = sum;
        }

        private long count;
        private double min;
        private double max;
        private double avg;
        private double sum;
    }

    private String tag;
    private String type;
    private long reached;
    private long total;
    private List<Hit> hits;
    private Aggregation aggregation;
}
