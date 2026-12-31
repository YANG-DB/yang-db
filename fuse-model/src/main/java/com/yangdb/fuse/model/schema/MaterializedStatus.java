package com.yangdb.fuse.model.schema;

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
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** how a materialized entity's index stands (ROADMAP F51.3): the answer of its routes, and part of a query's profile */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"entity", "index", "status", "lastRun", "failure"})
public class MaterializedStatus {
    /** nothing was built, or the transform was deleted */
    public static final String NONE = "none";
    public static final String RUNNING = "running";
    public static final String FINISHED = "finished";
    public static final String FAILED = "failed";
    public static final String STOPPED = "stopped";
    /** OpenSearch could not be asked, or did not say */
    public static final String UNKNOWN = "unknown";

    public MaterializedStatus() {
    }

    public MaterializedStatus(String entity, String index, String status, String lastRun, String failure) {
        this.entity = entity;
        this.index = index;
        this.status = status;
        this.lastRun = lastRun;
        this.failure = failure;
    }

    public String getEntity() {
        return entity;
    }

    public String getIndex() {
        return index;
    }

    public String getStatus() {
        return status;
    }

    /** when the last run finished (ISO 8601, UTC); absent unless the status is {@code finished} */
    public String getLastRun() {
        return lastRun;
    }

    /** why the last run failed; absent unless the status is {@code failed} */
    public String getFailure() {
        return failure;
    }

    private String entity;
    private String index;
    private String status;
    private String lastRun;
    private String failure;
}
