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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * F18: named columns and rows of plain values, the answer of a Cypher {@code RETURN} with an aggregate. A row is an
 * array in column order; a missing value is {@code null}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "resultType")
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"resultType", "queryId", "cursorId", "timestamp", "truncated", "columns", "rows"})
public class TableQueryResult extends QueryResultBase {
    public TableQueryResult() {
    }

    public TableQueryResult(List<String> columns, List<List<Object>> rows) {
        this.columns = columns;
        this.rows = rows;
    }

    /** a plain property, as in SubgraphQueryResult: a page's data is written as an Object, without the base class's type id */
    public String getResultType() {
        return "table";
    }

    public List<String> getColumns() {
        return columns;
    }

    public List<List<Object>> getRows() {
        return rows;
    }

    @Override
    public int getSize() {
        return rows.size();
    }

    //region Fields
    private List<String> columns = new ArrayList<>();
    private List<List<Object>> rows = new ArrayList<>();
    //endregion
}
