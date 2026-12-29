package com.yangdb.fuse.model.asgQuery;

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

import java.util.ArrayList;
import java.util.List;

/**
 * F18: what a Cypher {@code RETURN} with an aggregate asks for (docs/revival/F18_AGGREGATIONS_DESIGN.md): the columns of
 * the answer in {@code RETURN} order, then {@code ORDER BY}, {@code SKIP} and {@code LIMIT} over the groups. Every
 * column that is not an aggregate is a grouping key. The query's matches are planned and read as without it; the
 * cursor groups them.
 */
public class AsgAggregation {
    public enum Function {
        count, sum, avg, min, max
    }

    public AsgAggregation() {
    }

    public AsgAggregation(List<Column> columns, List<Order> orderBy, long skip, Long limit) {
        this.columns = columns;
        this.orderBy = orderBy;
        this.skip = skip;
        this.limit = limit;
    }

    public List<Column> getColumns() {
        return columns;
    }

    public List<Order> getOrderBy() {
        return orderBy;
    }

    /** groups left out from the start, after ordering */
    public long getSkip() {
        return skip;
    }

    /** the most groups returned; null without a {@code LIMIT} */
    public Long getLimit() {
        return limit;
    }

    /** one column: a grouping key {@code tag.property}, or an aggregate over the matches of a group */
    public static class Column {
        public Column() {
        }

        public Column(String name, Function function, boolean distinct, String tag, String property) {
            this.name = name;
            this.function = function;
            this.distinct = distinct;
            this.tag = tag;
            this.property = property;
        }

        public static Column key(String name, String tag, String property) {
            return new Column(name, null, false, tag, property);
        }

        /** the alias, or the text of the item */
        public String getName() {
            return name;
        }

        /** null for a grouping key */
        public Function getFunction() {
            return function;
        }

        /** {@code count(DISTINCT ...)} */
        public boolean isDistinct() {
            return distinct;
        }

        /** the pattern variable; null for {@code count(*)} */
        public String getTag() {
            return tag;
        }

        /** the property's name as the query writes it; null for {@code count(*)} and for a whole element */
        public String getProperty() {
            return property;
        }

        @JsonIgnore
        public boolean isKey() {
            return function == null;
        }

        //region Fields
        private String name;
        private Function function;
        private boolean distinct;
        private String tag;
        private String property;
        //endregion
    }

    /** one item of {@code ORDER BY}: the position of a column */
    public static class Order {
        public Order() {
        }

        public Order(int column, boolean descending) {
            this.column = column;
            this.descending = descending;
        }

        public int getColumn() {
            return column;
        }

        public boolean isDescending() {
            return descending;
        }

        //region Fields
        private int column;
        private boolean descending;
        //endregion
    }

    //region Fields
    private List<Column> columns = new ArrayList<>();
    private List<Order> orderBy = new ArrayList<>();
    private long skip;
    private Long limit;
    //endregion
}
