package com.yangdb.fuse.dispatcher.cursor;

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
import com.yangdb.fuse.model.results.QueryResultBase;

import java.util.function.LongSupplier;

/**
 * What a cursor that reads its whole query on its own (a projection, {@link Cursor#takeDrain}) reports to the page
 * driver, which saves how far it got: another engine task can then run it again (F35.3b). The calls come in this order,
 * from {@link #begin()} on the thread that asked for the page, else on the one that reads.
 */
public interface Drain {
    /** the reading starts: this engine task holds the cursor until {@link #end} */
    void begin();

    /**
     * the number of the first row this cursor saves: the one an earlier run of it had, else {@code firstFree}, which is
     * saved with the first page
     */
    long firstRow(LongSupplier firstFree);

    /**
     * a page was read, with no rows after the last one, and none of its rows is written yet
     *
     * @throws RuntimeException when they must not be: another engine task holds the cursor, it was deleted, its position
     *                          can't be saved, or an earlier run read other rows
     */
    void read(int size, QueryResultBase page);

    /**
     * the reading ended and no write is in flight
     *
     * @param failure null when every row was read
     * @throws RuntimeException when another engine task holds the cursor: the end is that task's to tell
     */
    void end(Throwable failure);
}
