package com.yangdb.fuse.dispatcher.driver;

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


import com.google.inject.Inject;
import com.yangdb.fuse.client.export.GraphWriterStrategy;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageBytes;
import com.yangdb.fuse.dispatcher.resource.PageReleasedException;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import javaslang.collection.Stream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

/**
 * Created by Roman on 12/15/2017.
 */
public abstract class PageDriverBase implements PageDriver {
    /**
     * setting: the bytes of rows (as JSON) a cursor keeps in memory for its earlier pages, besides its newest page. When
     * a new page takes it over, the oldest pages' rows are released: their ids, sizes and times stay, and a saved copy
     * (F35.2) still serves them; a released page with no saved copy answers 404. A negative value keeps every page
     * until its query is deleted or expires (before 0.19); 0 keeps only the newest page.
     */
    public static final String keptPageBytesName = "fuse.cursor.keptPageBytes";
    public static final long DEFAULT_KEPT_PAGE_BYTES = 16L * 1024 * 1024;

    //todo replace with proper writers injected via IOC
    private GraphWriterStrategy writerStrategy;


    //region Constructors
    @Inject
    public PageDriverBase(ResourceStore resourceStore, AppUrlSupplier urlSupplier, GraphWriterStrategy writerStrategy) {
        this.resourceStore = resourceStore;
        this.urlSupplier = urlSupplier;
        this.writerStrategy = writerStrategy;

    }

    @Inject(optional = true)
    public void setKeptPageBytes(@com.google.inject.name.Named(keptPageBytesName) long keptPageBytes) {
        this.keptPageBytes = keptPageBytes;
    }
    //endregion

    //region PageDriver Implementation
    @Override
    public Optional<PageResourceInfo> create(String queryId, String cursorId, int pageSize) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }
        //F35.3a: a saved cursor with no iterator here can't return more rows; say why instead of an empty page
        if (cursorResource.get().isRestored()) {
            throw new CursorInterruptedException(queryId, cursorId, cursorResource.get().getState());
        }

        //outer page id resource
        String pageId = cursorResource.get().getNextPageId();
        //create inner page resources
        createInnerPage(queryResource.get(), cursorId, pageSize);
        // F2.1: a capped query (shortestPath: one row) returns no more than its cap over all the cursor's pages
        final int maxRows = queryResource.get().getMaxRows();
        final int size = maxRows < 0 ? pageSize
                : Math.max(0, Math.min(pageSize, maxRows - queryResource.get().getRowsPaged(cursorId)));
        PageResource<QueryResultBase> pageResource = this.createResource(queryResource.get(), cursorResource.get(), pageId, size);
        if (maxRows >= 0) queryResource.get().addRowsPaged(cursorId, pageResource.getActualSize());
        //measured while serializing, stopping past the cap: a page over it is the only one this cursor keeps
        if (keptPageBytes >= 0 && pageResource.getData() != null)
            pageResource.setDataBytes(PageBytes.measure(pageResource.getData(), keptPageBytes).orElse(-1));
        this.resourceStore.addPageResource(queryId, cursorId, pageResource);
        cursorResource.get().releaseOldPages(keptPageBytes);
        // a page shorter than asked for means the cursor is exhausted: its Point in Time, if any, isn't needed anymore
        if (pageResource.getActualSize() < pageSize) {
            com.yangdb.fuse.dispatcher.provision.PointInTimes.release(
                    com.yangdb.fuse.dispatcher.provision.PointInTimes.cursorContext(queryId, cursorId));
            cursorResource.get().setState(CursorResource.DONE);
            //an empty page after the last rows: the client has seen the end, so the query may expire sooner
            if (pageResource.getActualSize() == 0) cursorResource.get().setDrained();
        }
        //F35.3a: the saved cursor's heartbeat and state, so another engine task can tell it running, done or interrupted
        this.resourceStore.updateCursor(queryId, cursorId, cursorResource.get().getState());

        return Optional.of(new PageResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId, pageId),
                pageId,
                pageSize,
                pageResource.getActualSize(),
                0,
                true));
    }

    private void createInnerPage(QueryResource queryResource, String cursorId, int pageSize) {
        queryResource.getInnerQueryResources().forEach(inner -> {
            create(inner.getQueryMetadata().getId(), cursorId, pageSize);
        });
    }

    @Override
    public Optional<StoreResourceInfo> getInfo(String queryId, String cursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }

        //F35.3a: a cursor read back from the system index lists its saved pages
        Iterable<PageResource> pages = cursorResource.get().isRestored() ?
                this.resourceStore.getPageResources(queryId, cursorId) : cursorResource.get().getPageResources();
        Iterable<String> resourceUrls = Stream.ofAll(pages)
                .sortBy(pageResource -> pageResource.getTimeCreated())
                .map(pageResource -> pageResource.getPageId())
                .map(pageId -> this.urlSupplier.resourceUrl(queryId, cursorId, pageId))
                .toJavaList();

        return Optional.of(new StoreResourceInfo(this.urlSupplier.pageStoreUrl(queryId, cursorId), null, resourceUrls));
    }

    @Override
    public Optional<PageResourceInfo> getInfo(String queryId, String cursorId, String pageId) {
        Optional<PageResource> pageResource = findPage(queryId, cursorId, pageId);
        if (!pageResource.isPresent()) {
            return Optional.empty();
        }

        return Optional.of(new PageResourceInfo(this.urlSupplier.resourceUrl(queryId, cursorId, pageId),
                pageId,
                pageResource.get().getRequestedSize(),
                pageResource.get().getActualSize(),
                pageResource.get().getExecutionTime(),
                pageResource.get().isAvailable(),
                pageResource.get().getData()));
    }

    @Override
    public Optional<Object> getData(String queryId, String cursorId, String pageId) {
        Optional<PageResource> pageResource = findPage(queryId, cursorId, pageId);
        if (!pageResource.isPresent()) {
            return Optional.empty();
        }

        return Optional.ofNullable(pageResource.get().getData());
    }

    /**
     * a page of a cursor this engine holds, else a finished page saved by any engine (F35.2: after a restart, or when
     * another engine task made it)
     */
    private Optional<PageResource> findPage(String queryId, String cursorId, String pageId) {
        Optional<PageResource> held = this.resourceStore.getQueryResource(queryId)
                .flatMap(queryResource -> queryResource.getCursorResource(cursorId))
                .flatMap(cursorResource -> cursorResource.getPageResource(pageId));
        if (held.isPresent()) {
            //the rows read once: a newer page may release them while this request answers
            final Object rows = held.get().getData();
            if (rows != null || !held.get().isReleased()) {
                return Optional.of(held.get().withResults(rows));
            }
        }
        //a page whose rows this engine released is served from its saved copy, as another engine task would
        Optional<PageResource> saved = this.resourceStore.getPageResource(queryId, cursorId, pageId)
                .filter(page -> !page.isReleased());
        if (saved.isPresent() || !held.isPresent()) {
            return saved;
        }
        throw new PageReleasedException(queryId, cursorId, pageId);
    }

    @Override
    public Optional<Object> format(String queryId, String cursorId, String pageId, LogicalGraphCursorRequest.GraphFormat format) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }

        if (cursorResource.get().getCursorRequest() instanceof CreateGraphCursorRequest) {
            try {
                AssignmentsQueryResult result = (AssignmentsQueryResult) getData(queryId, cursorId, pageId).get();
                Assignment graph = (Assignment) result.getAssignments().get(0);
                if (writerStrategy.writer(format).isPresent()) {
                    final ByteArrayOutputStream stream = new ByteArrayOutputStream();
                    writerStrategy.writer(format).get().writeGraph(stream, graph);
                    return Optional.of(new String(stream.toByteArray()));
                }
                return Optional.of(result);
            } catch (IOException e) {
                return Optional.of(new QueryResourceInfo().error(
                        new FuseError(Query.class.getSimpleName(), e)));
            }
        }
        return Optional.empty();

    }

    @Override
    public Optional<Boolean> delete(String queryId, String cursorId, String pageId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        //delete inner query pages
        queryResource.get().getInnerQueryResources().forEach(inner -> delete(inner.getQueryMetadata().getId(), cursorId, pageId));
        //delete outer resources
        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            //F35.2: a saved page of a cursor this engine doesn't hold
            return this.resourceStore.getPageResource(queryId, cursorId, pageId).isPresent() ?
                    Optional.of(this.resourceStore.deletePageResource(queryId, cursorId, pageId)) : Optional.empty();
        }

        cursorResource.get().deletePageResource(pageId);
        //the saved copy too (F35.2)
        this.resourceStore.deletePageResource(queryId, cursorId, pageId);
        return Optional.of(true);
    }
    //endregion

    //region Protected Abstract Methods
    protected abstract PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize);
    //endregion

    //region Fields
    protected ResourceStore resourceStore;
    protected final AppUrlSupplier urlSupplier;
    private long keptPageBytes = DEFAULT_KEPT_PAGE_BYTES;
    //endregion
}
