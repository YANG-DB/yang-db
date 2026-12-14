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

/**
 * F27: a cursor that returns the distinct nodes and edges a query matched ({@code SubgraphQueryResult}), each edge
 * with its ends, type, properties and the hop it was reached at, instead of one row per match.
 */
public class CreateSubgraphCursorRequest extends CreateCursorRequest {
    public static final String CursorType = "subgraph";

    public CreateSubgraphCursorRequest() {
        super(CursorType);
    }

    public CreateSubgraphCursorRequest(CreatePageRequest createPageRequest) {
        super(CursorType, createPageRequest);
    }

    public CreateSubgraphCursorRequest(Include include, CreatePageRequest createPageRequest) {
        super(CursorType, include, createPageRequest);
    }

    /** F25: when set, each node also has a {@code score} and nodes come best first; unset (null) leaves the output as is */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public SubgraphRank getRank() {
        return rank;
    }

    public void setRank(SubgraphRank rank) {
        this.rank = rank;
    }

    public CreateSubgraphCursorRequest withRank(SubgraphRank rank) {
        setRank(rank);
        return this;
    }

    @Override
    public void validate() {
        super.validate();
        if (rank != null) {
            rank.validate();
        }
    }

    private SubgraphRank rank;
}
