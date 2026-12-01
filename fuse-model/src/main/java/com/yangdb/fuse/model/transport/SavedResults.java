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
 * The queries that have saved results ({@code GET /fuse/projection}, ROADMAP F22.3): one entry per query, newest
 * first, with where its rows are and how many there are.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SavedResults {
    private long queries;
    private long rows;
    private List<Query> results = new ArrayList<>();

    public SavedResults() {
    }

    public SavedResults(long queries, long rows, List<Query> results) {
        this.queries = queries;
        this.rows = rows;
        this.results = results;
    }

    /** how many queries have saved results (all of them, not only those listed) */
    public long getQueries() {
        return queries;
    }

    /** saved rows in all */
    public long getRows() {
        return rows;
    }

    /** the queries listed, newest first */
    public List<Query> getResults() {
        return results;
    }

    /** One query's saved results. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Query {
        private String queryId;
        private String ontology;
        private String index;
        private long rows;
        private Long created;

        public Query() {
        }

        public Query(String queryId, String ontology, String index, long rows, Long created) {
            this.queryId = queryId;
            this.ontology = ontology;
            this.index = index;
            this.rows = rows;
            this.created = created;
        }

        public String getQueryId() {
            return queryId;
        }

        /** the ontology the rows were saved for; absent for rows in the shared index of 0.12 and before */
        public String getOntology() {
            return ontology;
        }

        /** the index holding the rows: projection_&lt;ontology&gt;, or projection (0.12 and before) */
        public String getIndex() {
            return index;
        }

        public long getRows() {
            return rows;
        }

        /** when the query was created, epoch milliseconds: what {@code olderThan} compares with */
        public Long getCreated() {
            return created;
        }
    }

    /** What a delete removed ({@code DELETE /fuse/query/{id}/projection}, {@code DELETE /fuse/projection}). */
    public static class Deleted {
        private long deleted;
        private String queryId;
        private String olderThan;

        public Deleted() {
        }

        public Deleted(long deleted, String queryId, String olderThan) {
            this.deleted = deleted;
            this.queryId = queryId;
            this.olderThan = olderThan;
        }

        /** saved rows deleted */
        public long getDeleted() {
            return deleted;
        }

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public String getQueryId() {
            return queryId;
        }

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public String getOlderThan() {
            return olderThan;
        }
    }
}
