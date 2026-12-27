package com.yangdb.fuse.dispatcher.cursor;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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



import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.model.results.QueryResultBase;

/**
 * Created by lior.perry on 06/03/2017.
 */
public interface Cursor<T> extends CursorRuntimeProvision {
    QueryResultBase getNextResults(int numResults);
    T getContext();

    /**
     * True while the cursor reads its query on its own, with no client call to mark the query as used: a projection
     * drained on a background thread (Q70). The store keeps such a query from expiring, since its expiry clears the
     * scrolls and Point in Time the cursor is still reading.
     */
    default boolean isBusy() {
        return false;
    }

    /**
     * True when no rows are left after the page just returned: the page driver then marks the cursor done and deletes
     * its Point in Time. A cursor whose pages are not simply its next rows overrides it: a graph cursor's page is one
     * row however many it read (Q96).
     *
     * @param asked    the page size the client asked for
     * @param returned the size of the page returned
     */
    default boolean isExhausted(int asked, int returned) {
        return returned < asked;
    }

    /**
     * Runs {@code then} once a cursor that reads on after it answered ({@link #isBusy()}) has read its last row or
     * failed, on the thread that read it; at once if it already has. Any other cursor never runs it: {@link #isExhausted} says when it ends.
     */
    default void whenExhausted(Runnable then) {
    }

}
