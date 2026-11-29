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
import com.yangdb.fuse.model.results.AssignmentsQueryResult;

/**
 * One page of a query's saved (projected) results, read back from the projection index
 * ({@code GET /fuse/query/{queryId}/projection}).
 * <p>
 * Rows are numbered from 0 in the order the query produced them ({@code rowId}). A page holds the rows after
 * {@link #getAfter()} (or from the start), in order; {@link #getNext()} is the value to pass as {@code after} for the
 * following page, or null after the last row. Paging needs no server-side state: any page can be requested at any
 * time, even after the query itself has expired.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProjectionPage {
    private String queryId;
    private long total;
    private int pageSize;
    private Long after;
    private Long next;
    private int returned;
    private AssignmentsQueryResult results;

    public ProjectionPage() {
    }

    public ProjectionPage(String queryId, long total, int pageSize, Long after, Long next, AssignmentsQueryResult results) {
        this.queryId = queryId;
        this.total = total;
        this.pageSize = pageSize;
        this.after = after;
        this.next = next;
        this.results = results;
        this.returned = results == null || results.getAssignments() == null ? 0 : results.getAssignments().size();
    }

    /** the query whose saved results these are */
    public String getQueryId() {
        return queryId;
    }

    /** the number of saved rows for the query */
    public long getTotal() {
        return total;
    }

    /** the requested page size */
    public int getPageSize() {
        return pageSize;
    }

    /** the rowId this page starts after (null for the first page) */
    public Long getAfter() {
        return after;
    }

    /** the {@code after} value of the next page; null when this page holds the last row */
    public Long getNext() {
        return next;
    }

    /** the number of rows in this page */
    public int getReturned() {
        return returned;
    }

    /** the rows, in the same format as a cursor page */
    public AssignmentsQueryResult getResults() {
        return results;
    }
}
