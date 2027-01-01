package com.yangdb.fuse.dispatcher.resource.store;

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



import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequest;

import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Created by lior.perry on 06/03/2017.
 */
public interface ResourceStore extends Predicate<CreateQueryRequest.StorageType> {
    Collection<QueryResource> getQueryResources();
    Collection<QueryResource> getQueryResources(Predicate<String> predicate);
    Optional<QueryResource> getQueryResource(String queryId);
    Optional<CursorResource> getCursorResource(String queryId, String cursorId);
    Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId);

    boolean addQueryResource(QueryResource queryResource);
    boolean deleteQueryResource(String queryId);

    /**
     * Q120: a new query of {@code caller} must not take this id: the query stored under it was created by another
     * caller. A query whose owner is not known (saved with authentication off) is nobody's
     */
    boolean isOwnedByAnother(String queryId, String caller);

    boolean addCursorResource(String queryId, CursorResource cursorResource);
    boolean deleteCursorResource(String queryId, String cursorId);

    boolean addPageResource(String queryId, String cursorId, PageResource pageResource);
    boolean deletePageResource(String queryId, String cursorId, String pageId);

    /**
     * add a finished page, knowing its query (F35.2: a saved page expires with the query's ttl); stores that keep
     * pages with their cursor ignore the query
     */
    default boolean addPageResource(String queryId, String cursorId, PageResource pageResource, QueryMetadata query) {
        return addPageResource(queryId, cursorId, pageResource);
    }

    /**
     * add a cursor, knowing its query (F35.3a: a saved cursor expires with the query's ttl); stores that keep cursors
     * with their query ignore the query
     */
    default boolean addCursorResource(String queryId, CursorResource cursorResource, QueryMetadata query) {
        return addCursorResource(queryId, cursorResource);
    }

    /**
     * record that this engine task served a cursor a page, and the cursor's state after it (F35.3a: the heartbeat
     * that tells a running cursor from an interrupted one); stores that hold the cursor itself do nothing
     */
    default boolean updateCursor(String queryId, String cursorId, String state) {
        return false;
    }

    /**
     * F35.3b: make sure this engine task holds a saved cursor on a Point in Time, taking it over when no other task
     * does; the document is written only when the last heartbeat is getting old. The cursor and its query then expire a
     * ttl from now, as they do in memory
     *
     * @return false when another engine task holds it
     */
    default boolean renewCursor(QueryMetadata query, CursorResource cursor) {
        return true;
    }

    /**
     * F35.3b: record the position and state of a cursor this engine task holds, after a page
     *
     * @return false when another engine task took the cursor over: that page is the other task's to return
     */
    default boolean saveCursor(QueryMetadata query, CursorResource cursor) {
        return true;
    }

    /**
     * F35.3b: renew the heartbeat of a cursor, and extend its Point in Time (Q170), while a page of it is read or waits to
     * be, however long that takes
     *
     * @return stops it
     */
    default Runnable keepCursorAlive(QueryMetadata query, CursorResource cursor) {
        return () -> { };
    }

    /** F35.3b: this engine task holds the cursor, so its Point in Time is this task's to release */
    default boolean holdsCursor(String queryId, String cursorId) {
        return true;
    }

    /**
     * keep in this engine task a query read back from the system index with its plan (F35.3b), so a cursor built on it
     * is found again with its iterator; stores that already hold their queries in memory do nothing
     */
    default boolean keepQueryResource(QueryResource queryResource) {
        return false;
    }

    /**
     * the saved pages of a cursor, oldest first, without their rows (F35.3a: the page list of a cursor this engine
     * task doesn't hold)
     */
    default java.util.List<PageResource> getPageResources(String queryId, String cursorId) {
        return java.util.Collections.emptyList();
    }

    /**
     * delete the saved pages whose expiry time is before {@code now} (F35.2, with F22.3's clean-up), and from F35.3a
     * the expired query and cursor documents too
     *
     * @return the number of documents deleted
     */
    default long deleteExpiredPages(long now) {
        return 0;
    }

    /** number of open cursors across all stored queries (F15 gauge) */
    default long cursorCount() {
        return 0;
    }
}
