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
 * F26: a traversal ran out of a budget and its cursor asked to fail ({@code onBreach: fail}, the default).
 */
public class BudgetExceededException extends RuntimeException {
    public BudgetExceededException(BudgetBreach breach) {
        super(breach.message());
        this.breach = breach;
    }

    /**
     * Q53: the budget refusal in {@code e} or in its causes (a cursor or the traversal may wrap it), else null
     */
    public static BudgetExceededException in(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof BudgetExceededException) {
                return (BudgetExceededException) t;
            }
        }
        return null;
    }

    public BudgetBreach getBreach() {
        return breach;
    }

    /**
     * F12: the budget that ran out, rendered next to the message where a route answers this exception as its error
     * (the page route); null, not rendered, for a neighbourhood too large ({@code maxIds})
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getBudget() {
        return BudgetBreach.MAX_IDS.equals(breach.getBudget()) ? null : breach.getBudget();
    }

    /** F12: the limit that ran out, rendered next to the message */
    public long getLimit() {
        return breach.getLimit();
    }

    /** F12: the hop where it ran out, rendered next to the message */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getHop() {
        return breach.getHop();
    }

    private final BudgetBreach breach;
}
