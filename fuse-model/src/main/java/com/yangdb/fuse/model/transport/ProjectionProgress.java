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
import com.yangdb.fuse.model.budget.BudgetBreach;

/**
 * How far saving a query's results has got ({@code GET /fuse/query/{id}/projection/progress}, ROADMAP F22.3):
 * its state, the rows and pages (bulk batches) saved so far, and how many documents the bulk writes refused.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProjectionProgress {
    public enum State {running, done, failed}

    private String queryId;
    private State state = State.running;
    private long rows;
    private long pages;
    private long errors;
    private long readNanos;
    private long engineNanos;
    private long writeNanos;
    private long startedAt;
    private Long finishedAt;
    private String error;
    private BudgetBreach truncated;

    public ProjectionProgress() {
    }

    public ProjectionProgress(String queryId, long startedAt) {
        this.queryId = queryId;
        this.startedAt = startedAt;
    }

    public String getQueryId() { return queryId; }

    public State getState() { return state; }

    /** rows saved so far */
    public long getRows() { return rows; }

    /** bulk batches saved so far */
    public long getPages() { return pages; }

    /** documents the bulk writes refused; a bulk that failed as a whole counts as one */
    public long getErrors() { return errors; }

    /** time spent waiting for OpenSearch to answer the query's searches and scrolls */
    public long getReadNanos() { return readNanos; }

    /** the rest of each page: the traversal between searches, turning rows into documents, preparing the index once */
    public long getEngineNanos() { return engineNanos; }

    /** time the reading waited for the bulk writes: sending each, waiting for a free slot, retries, the last answers */
    public long getWriteNanos() { return writeNanos; }

    public long getStartedAt() { return startedAt; }

    public Long getFinishedAt() { return finishedAt; }

    /** why it failed and why documents were refused; also set when the state is {@code done} with {@code errors} */
    public String getError() { return error; }

    /** Q72: what cut the rows of a {@code done} projection short, as a page's {@code truncated}; null when it is whole */
    public BudgetBreach getTruncated() { return truncated; }

    public void setQueryId(String queryId) { this.queryId = queryId; }

    public void setState(State state) { this.state = state; }

    public void setRows(long rows) { this.rows = rows; }

    public void setPages(long pages) { this.pages = pages; }

    public void setErrors(long errors) { this.errors = errors; }

    public void setReadNanos(long readNanos) { this.readNanos = readNanos; }

    public void setEngineNanos(long engineNanos) { this.engineNanos = engineNanos; }

    public void setWriteNanos(long writeNanos) { this.writeNanos = writeNanos; }

    public void setStartedAt(long startedAt) { this.startedAt = startedAt; }

    public void setFinishedAt(Long finishedAt) { this.finishedAt = finishedAt; }

    public void setError(String error) { this.error = error; }

    public void setTruncated(BudgetBreach truncated) { this.truncated = truncated; }

    /** a copy, so a reader never sees a record change under it */
    public ProjectionProgress copy() {
        ProjectionProgress c = new ProjectionProgress(queryId, startedAt);
        c.state = state;
        c.rows = rows;
        c.pages = pages;
        c.errors = errors;
        c.readNanos = readNanos;
        c.engineNanos = engineNanos;
        c.writeNanos = writeNanos;
        c.finishedAt = finishedAt;
        c.error = error;
        c.truncated = truncated;
        return c;
    }
}
