package com.yangdb.fuse.model.budget;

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

/**
 * F26: which traversal budget ran out, its limit, and the hop it ran out at. It is the {@code truncated} field of a
 * result cut short by {@code onBreach: truncate}, and the content of the error of a call refused by {@code fail}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class BudgetBreach {
    public BudgetBreach() {
    }

    public BudgetBreach(String budget, long limit, String hop) {
        this.budget = budget;
        this.limit = limit;
        this.hop = hop;
    }

    /** F29: the neighbourhood cursor's cap on the distinct ids of its filter */
    public static final String MAX_IDS = "maxIds";

    /**
     * Q69: the engine's cap on the rows one search of a step reads when the step has no limit of its own
     * ({@code opensearch.default_search_size})
     */
    public static final String SCAN_LIMIT = "scanLimit";

    /**
     * Q73: the engine's cap on the {@code LIMIT} a query asks for ({@code opensearch.max_search_size}). It only flags a
     * result; it never refuses a call
     */
    public static final String LIMIT_CAP = "limitCap";

    /** one of {@code maxNodes}, {@code maxFrontier}, {@code maxEdgesPerNode}, {@code maxPaths}, {@code timeoutMs}, or a cap: {@code maxIds}, {@code scanLimit}, {@code limitCap} */
    public String getBudget() {
        return budget;
    }

    public void setBudget(String budget) {
        this.budget = budget;
    }

    public long getLimit() {
        return limit;
    }

    public void setLimit(long limit) {
        this.limit = limit;
    }

    /** the hop: the pattern tag of the step (the relationship's tag, or the start node's), else its position */
    public String getHop() {
        return hop;
    }

    public void setHop(String hop) {
        this.hop = hop;
    }

    /** the error's text: the budget, its limit, the hop, and what to do */
    public String message() {
        if (MAX_IDS.equals(budget)) {
            // F29: the neighbourhood cursor's filter, not a traversal budget
            return "neighbourhood too large: more than maxIds=" + limit + " distinct nodes reached under '" + hop
                    + "'. Narrow the pattern, raise createCursorRequest.maxIds up to the engine's cap "
                    + "(fuse.neighbourhood.maxIds), or search the first maxIds nodes with "
                    + "createCursorRequest.budget.onBreach=truncate";
        }
        if (SCAN_LIMIT.equals(budget)) {
            // Q69: the engine's scan cap, not a traversal budget
            return "scan limit reached: more than opensearch.default_search_size=" + limit + " rows read under '" + hop
                    + "'. Narrow the pattern, read fewer rows (a LIMIT under the cap), raise the engine's "
                    + "opensearch.default_search_size, or ask for the first rows, flagged truncated, with "
                    + "createCursorRequest.budget.onBreach=truncate";
        }
        if (LIMIT_CAP.equals(budget)) {
            // Q73: the engine's cap on a LIMIT, not a traversal budget
            return "LIMIT lowered: the first " + limit + " rows under '" + hop + "', the most the engine returns for a "
                    + "LIMIT (opensearch.max_search_size)";
        }
        return "traversal budget exceeded: " + budget + "=" + limit + " at hop '" + hop + "'. Narrow the pattern, "
                + "raise the budget up to the engine's cap (fuse.traversal.budget." + budget + "), or ask for a "
                + "truncated result with createCursorRequest.budget.onBreach=truncate";
    }

    @Override
    public String toString() {
        return message();
    }

    private String budget;
    private long limit;
    private String hop;
}
