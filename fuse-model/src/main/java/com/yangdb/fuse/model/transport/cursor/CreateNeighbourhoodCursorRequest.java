package com.yangdb.fuse.model.transport.cursor;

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
import com.yangdb.fuse.model.transport.CreatePageRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * F29: search and aggregate inside a neighbourhood. The cursor runs the query's pattern, collects the distinct ids of
 * the nodes reached under {@link #getTag() tag}, and runs one search on that type's index with those ids as a filter:
 * a text query ({@link Text}), the k nearest vectors ({@link Knn}) and / or the most frequent values of a field
 * ({@link Aggregate}). The page's data is a {@code NeighbourhoodQueryResult}.
 * <pre>
 * "createCursorRequest": {"cursorType": "neighbourhood", "tag": "d",
 *     "text": {"field": "name", "query": "Vermithrax"}, "aggregate": {"field": "color", "size": 10},
 *     "maxIds": 1000, "createPageRequest": {"pageSize": 20}}
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CreateNeighbourhoodCursorRequest extends CreateCursorRequest {
    public static final String CursorType = "neighbourhood";

    public CreateNeighbourhoodCursorRequest() {
        super(CursorType);
    }

    public CreateNeighbourhoodCursorRequest(CreatePageRequest createPageRequest) {
        super(CursorType, createPageRequest);
    }

    /** the pattern variable whose reached nodes are the neighbourhood */
    public String getTag() {
        return tag;
    }

    public void setTag(String tag) {
        this.tag = tag;
    }

    public CreateNeighbourhoodCursorRequest withTag(String tag) {
        this.tag = tag;
        return this;
    }

    public Text getText() {
        return text;
    }

    public void setText(Text text) {
        this.text = text;
    }

    public CreateNeighbourhoodCursorRequest withText(Text text) {
        this.text = text;
        return this;
    }

    public Knn getKnn() {
        return knn;
    }

    public void setKnn(Knn knn) {
        this.knn = knn;
    }

    public CreateNeighbourhoodCursorRequest withKnn(Knn knn) {
        this.knn = knn;
        return this;
    }

    public Aggregate getAggregate() {
        return aggregate;
    }

    public void setAggregate(Aggregate aggregate) {
        this.aggregate = aggregate;
    }

    public CreateNeighbourhoodCursorRequest withAggregate(Aggregate aggregate) {
        this.aggregate = aggregate;
        return this;
    }

    /** lowers the engine's cap on the distinct ids put in the filter ({@code fuse.neighbourhood.maxIds}) */
    public Long getMaxIds() {
        return maxIds;
    }

    public void setMaxIds(Long maxIds) {
        this.maxIds = maxIds;
    }

    public CreateNeighbourhoodCursorRequest withMaxIds(Long maxIds) {
        this.maxIds = maxIds;
        return this;
    }

    /** a text query: {@code match} on {@code field}, or {@code query_string} over every field when it is absent */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Text {
        public Text() {
        }

        public Text(String field, String query) {
            this.field = field;
            this.query = query;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public String getQuery() {
            return query;
        }

        public void setQuery(String query) {
            this.query = query;
        }

        private String field;
        private String query;
    }

    /** the k nearest vectors of a {@code knn_vector} field, among the neighbourhood */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Knn {
        public Knn() {
        }

        public Knn(String field, List<Float> vector, Integer k) {
            this.field = field;
            this.vector = vector;
            this.k = k;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public List<Float> getVector() {
            return vector;
        }

        public void setVector(List<Float> vector) {
            this.vector = vector;
        }

        public Integer getK() {
            return k;
        }

        public void setK(Integer k) {
            this.k = k;
        }

        private String field;
        private List<Float> vector = new ArrayList<>();
        private Integer k;
    }

    /** the most frequent values of a field (and, for a number, its stats) over the neighbourhood's matches */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Aggregate {
        public Aggregate() {
        }

        public Aggregate(String field, Integer size) {
            this.field = field;
            this.size = size;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public Integer getSize() {
            return size;
        }

        public void setSize(Integer size) {
            this.size = size;
        }

        private String field;
        private Integer size;
    }

    private String tag;
    private Text text;
    private Knn knn;
    private Aggregate aggregate;
    private Long maxIds;
}
