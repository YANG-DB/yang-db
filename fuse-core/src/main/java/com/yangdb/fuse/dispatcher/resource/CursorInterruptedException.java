package com.yangdb.fuse.dispatcher.resource;

/*-
 * #%L
 * fuse-core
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
 * A page was asked of a cursor this engine task can't read on (F35.3a, F35.3b): another engine task holds it, for as
 * long as its lease runs, or the cursor can't continue without the iterator that was lost. The pages it already
 * returned can still be read.
 */
public class CursorInterruptedException extends RuntimeException {
    /** which cursors continue on another engine task, or after a restart */
    static final String CONTINUES = "only a paths, forwardPaths, csv, subgraph or projection cursor that reads one Point in Time "
            + "(\"consistent\": true, or opensearch.paging.mode = pit) continues on another engine task or after a restart";
    private final String state;
    private final Long retryAfterSeconds;

    public CursorInterruptedException(String queryId, String cursorId, String state) {
        this(queryId, cursorId, state, reason(state), null);
    }

    private CursorInterruptedException(String queryId, String cursorId, String state, String reason, Long retryAfterSeconds) {
        super("cursor " + queryId + "/" + cursorId + " can't return more pages here (" + state + "): " + reason
                + ". The pages it already returned can still be read"
                + (retryAfterSeconds == null ? "; post the query again to run it from the start." : "."));
        this.state = state;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** F35.3b: another engine task holds the cursor for {@code millisLeft} more, unless it serves a page until then */
    public static CursorInterruptedException heldElsewhere(String queryId, String cursorId, long millisLeft) {
        final long seconds = Math.max(1, (millisLeft + 999) / 1000);
        return new CursorInterruptedException(queryId, cursorId, CursorResource.RUNNING_ELSEWHERE,
                "another engine task holds it; ask again after " + seconds + " s, when its lease has run out, or ask that task",
                seconds);
    }

    /** F35.3b: a cursor on a Point in Time that can't go on, and why */
    public static CursorInterruptedException notResumable(String queryId, String cursorId, String reason) {
        return new CursorInterruptedException(queryId, cursorId, CursorResource.INTERRUPTED, reason, null);
    }

    private static String reason(String state) {
        return CursorResource.RUNNING_ELSEWHERE.equals(state) ?
                "another engine task holds its iterator: ask that task; " + CONTINUES :
                CursorResource.DONE.equals(state) ? "it returned its last page" :
                CursorResource.FAILED.equals(state) ? "its projection failed, so rows may be missing from the saved results" :
                "the engine task that ran it restarted or stopped before its last page; " + CONTINUES;
    }

    public String getState() {
        return state;
    }

    /** F35.3b: when another engine task's lease on the cursor runs out; null when asking again does not help */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
