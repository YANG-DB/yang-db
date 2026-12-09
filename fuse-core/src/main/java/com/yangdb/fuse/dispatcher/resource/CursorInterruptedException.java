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

/**
 * A page was asked of a cursor this engine task holds no iterator for (F35.3a): its engine task restarted before
 * the cursor's last page, or another engine task holds it. The pages it already returned can still be read.
 */
public class CursorInterruptedException extends RuntimeException {
    private final String state;

    public CursorInterruptedException(String queryId, String cursorId, String state) {
        super(message(queryId, cursorId, state));
        this.state = state;
    }

    private static String message(String queryId, String cursorId, String state) {
        final String why = CursorResource.RUNNING_ELSEWHERE.equals(state) ?
                "another engine task holds its iterator: ask that task, or retry after the lease time" :
                CursorResource.DONE.equals(state) ? "it returned its last page" :
                "the engine task that ran it restarted or stopped before its last page";
        return "cursor " + queryId + "/" + cursorId + " can't return more pages here (" + state + "): " + why
                + ". The pages it already returned can still be read; post the query again to run it from the start.";
    }

    public String getState() {
        return state;
    }
}
