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
     * delete the saved pages whose expiry time is before {@code now} (F35.2, with F22.3's clean-up)
     *
     * @return the number of pages deleted
     */
    default long deleteExpiredPages(long now) {
        return 0;
    }

    /** number of open cursors across all stored queries (F15 gauge) */
    default long cursorCount() {
        return 0;
    }
}
