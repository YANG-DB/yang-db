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
import com.google.inject.Provider;
import com.yangdb.fuse.client.export.GraphWriterStrategy;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageBytes;
import com.yangdb.fuse.dispatcher.resource.PageReleasedException;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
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
import java.util.function.BooleanSupplier;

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

    /** a provider: the cursor driver is itself built with this page driver */
    @Inject
    public void setCursorDriver(Provider<CursorDriver> cursorDriver) {
        this.cursorDriver = cursorDriver;
    }
    //endregion

    //region PageDriver Implementation
    @Override
    public Optional<PageResourceInfo> create(String queryId, String cursorId, int pageSize) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = this.resourceStore.getCursorResource(queryId, cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }
        if (cursorResource.get().isRestored()) {
            refuseUnlessContinues(queryResource.get(), cursorResource.get());
        } else if (cursorResource.get().getLease() == null) {
            return Optional.of(nextPage(queryResource.get(), cursorResource.get(), pageSize));
        }
        //F35.3b: the requests of a cursor that may move between engine tasks run one by one here, on one copy of its query
        this.resourceStore.keepQueryResource(queryResource.get());
        final QueryResource query = this.resourceStore.getQueryResource(queryId).orElse(queryResource.get());
        synchronized (query.cursorLock(cursorId)) {
            return nextPageAsHolder(query, cursorId, pageSize);
        }
    }

    /**
     * F35.3a: a saved cursor with no iterator here can't return more rows unless it can be taken over (F35.3b); say why
     * instead of an empty page
     */
    private void refuseUnlessContinues(QueryResource query, CursorResource saved) {
        final String queryId = query.getQueryMetadata().getId();
        final CursorPosition position = saved.getPosition();
        if (position == null) {
            throw new CursorInterruptedException(queryId, saved.getCursorId(), saved.getState());
        }
        if (CursorResource.RUNNING_ELSEWHERE.equals(saved.getState())) {
            throw CursorInterruptedException.heldElsewhere(queryId, saved.getCursorId(), saved.getLease().getMillisLeft());
        }
        if (!query.hasExecutionPlan()) {
            throw CursorInterruptedException.notResumable(queryId, saved.getCursorId(), "the plan of its query is not saved");
        }
        if (position.getQueryCreated() != query.getQueryMetadata().getCreationTime()) {
            throw CursorInterruptedException.notResumable(queryId, saved.getCursorId(),
                    "a query was posted again with the id of its query");
        }
    }

    /** F35.3b: the next page of a cursor this engine task holds, or takes over from one that is gone */
    private Optional<PageResourceInfo> nextPageAsHolder(QueryResource query, String cursorId, int pageSize) {
        final String queryId = query.getQueryMetadata().getId();
        //read again: the request before this one may have taken it over, lost it or returned its last page
        final Optional<CursorResource> found = this.resourceStore.getCursorResource(queryId, cursorId);
        if (!found.isPresent()) {
            return Optional.empty();
        }
        final boolean restored = found.get().isRestored();
        if (restored) {
            refuseUnlessContinues(query, found.get());
        }
        final CursorResource cursor = restored ?
                this.cursorDriver.get().resume(query, found.get()).withPosition(found.get().getPosition()) : found.get();
        if (CursorResource.DONE.equals(found.get().getState())) {
            //nothing left to read, so nobody has to hold it: its pages from here on have no rows
            cursor.setState(CursorResource.DONE);
            cursor.withLease(null);
            if (restored) {
                query.addCursorResource(cursorId, cursor.resumedAfter(cursor.getPosition().pageSizes().size()));
            }
            return Optional.of(nextPage(query, cursor, pageSize));
        }
        if (restored) {
            cursor.withLease(found.get().getLease());
        }
        if (!this.resourceStore.renewCursor(queryId, cursor)) {
            throw lost(query, cursor);
        }
        final Runnable stopHeartbeat = this.resourceStore.keepCursorAlive(queryId, cursor);
        boolean inStep = false;
        try {
            if (restored) {
                //before the replay, however long: a query none of whose cursors is open may expire sooner
                query.addCursorResource(cursorId, cursor);
                skipReturnedPages(query, cursor);
            }
            final PageResourceInfo page = nextPage(query, cursor, pageSize);
            inStep = true;
            return Optional.of(page);
        } catch (RuntimeException e) {
            inStep = staysRefused(e);
            throw e;
        } finally {
            stopHeartbeat.run();
            //whatever failed, rows read before it would be missing from the next page. No lease: its saved copy is gone
            if (!inStep && cursor.getLease() != null) surrender(query, cursor);
        }
    }

    /** a budget that ran out is out for all later pages, so the iterator is kept; a time limit starts anew with each page */
    private static boolean staysRefused(RuntimeException e) {
        final BudgetExceededException refused = BudgetExceededException.in(e);
        return refused != null && !TraversalBudget.TIMEOUT_MS.equals(refused.getBudget());
    }

    /** F35.3b: reads the pages the cursor returned so far, at the sizes they had, and drops them */
    private void skipReturnedPages(QueryResource query, CursorResource cursor) {
        final CursorPosition position = cursor.getPosition();
        CursorPosition reached = CursorPosition.start(position.getPointInTime(), position.getQueryCreated());
        query.forgetRowsPaged(cursor.getCursorId());
        for (int size : position.pageSizes()) {
            final PageResource<QueryResultBase> page = this.createResource(query, cursor, cursor.getNextPageId(), size);
            query.addRowsPaged(cursor.getCursorId(), page.getActualSize());
            reached = reached.after(size, page.getData());
        }
        if (reached.getDigest() != position.getDigest()) {
            throw CursorInterruptedException.notResumable(query.getQueryMetadata().getId(), cursor.getCursorId(),
                    "reading its query again gave other rows than the ones it returned");
        }
        cursor.resumedAfter(position.pageSizes().size());
    }

    /** another engine task holds the cursor now */
    private CursorInterruptedException lost(QueryResource query, CursorResource cursor) {
        surrender(query, cursor);
        final String queryId = query.getQueryMetadata().getId();
        return CursorInterruptedException.heldElsewhere(queryId, cursor.getCursorId(), this.resourceStore
                .getCursorResource(queryId, cursor.getCursorId()).map(now -> now.getLease().getMillisLeft()).orElse(0L));
    }

    /**
     * this task drops the cursor's iterator, because another task holds the cursor or because the iterator is ahead of
     * the saved position. Asked again, this task takes the cursor over and reads on from that position, as any would.
     */
    private static void surrender(QueryResource query, CursorResource cursor) {
        PointInTimes.forget(PointInTimes.cursorContext(query.getQueryMetadata().getId(), cursor.getCursorId()));
        cursor.surrender();
    }

    private PageResourceInfo nextPage(QueryResource query, CursorResource cursor, int pageSize) {
        final String queryId = query.getQueryMetadata().getId();
        final String cursorId = cursor.getCursorId();
        //outer page id resource
        String pageId = cursor.getNextPageId();
        //create inner page resources
        createInnerPage(query, cursorId, pageSize);
        // F2.1: a capped query (shortestPath: one row) returns no more than its cap over all the cursor's pages
        final int maxRows = query.getMaxRows();
        final int size = maxRows < 0 ? pageSize
                : Math.max(0, Math.min(pageSize, maxRows - query.getRowsPaged(cursorId)));
        final PageResource<QueryResultBase> pageResource = this.createResource(query, cursor, pageId, size);
        if (maxRows >= 0) query.addRowsPaged(cursorId, pageResource.getActualSize());
        //measured while serializing, stopping past the cap: a page over it is the only one this cursor keeps
        if (keptPageBytes >= 0 && pageResource.getData() != null)
            pageResource.setDataBytes(PageBytes.measure(pageResource.getData(), keptPageBytes).orElse(-1));
        //F35.3b: a page another engine task has to return now is not saved over that task's
        requireHeld(query, cursor, pageId, () -> this.resourceStore.renewCursor(queryId, cursor));
        this.resourceStore.addPageResource(queryId, cursorId, pageResource);
        cursor.releaseOldPages(keptPageBytes);
        final boolean last = cursor.getCursor().isExhausted(pageSize, pageResource.getActualSize());
        if (last) markDone(cursor, pageResource);
        if (cursor.getLease() == null) {
            //F35.3a: the saved cursor's heartbeat and state, so another engine task can tell it running, done or interrupted
            this.resourceStore.updateCursor(queryId, cursorId, cursor.getState());
        } else {
            //a page is returned only once the saved cursor counts it, else another task would return its rows again
            cursor.withPosition(cursor.getPosition().after(size, pageResource.getData()));
            requireHeld(query, cursor, pageId, () -> this.resourceStore.saveCursor(queryId, cursor));
        }
        // an exhausted cursor doesn't need its Point in Time, if any, anymore
        if (last) {
            PointInTimes.release(PointInTimes.cursorContext(queryId, cursorId));
        } else {
            //Q96: an async projection reads on after this answer. Asked after the state above is saved, so `done` is saved last
            cursor.getCursor().whenExhausted(() -> {
                //deleted meanwhile, its Point in Time with it; its ids may be another cursor's now (the query posted again)
                if (this.resourceStore.getCursorResource(queryId, cursorId).orElse(null) != cursor) return;
                markDone(cursor, pageResource);
                PointInTimes.release(PointInTimes.cursorContext(queryId, cursorId));
                this.resourceStore.updateCursor(queryId, cursorId, cursor.getState());
            });
        }

        return new PageResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId, pageId),
                pageId,
                pageSize,
                pageResource.getActualSize(),
                0,
                true);
    }

    private static void markDone(CursorResource cursor, PageResource<QueryResultBase> lastPage) {
        cursor.setState(CursorResource.DONE);
        //an empty page after the last rows: the client has seen the end, so the query may expire sooner
        if (lastPage.getActualSize() == 0) cursor.setDrained();
    }

    /** F35.3b: a page that was read is returned only if {@code write} finds that this engine task holds the cursor */
    private void requireHeld(QueryResource query, CursorResource cursor, String pageId, BooleanSupplier write) {
        final boolean held;
        try {
            held = write.getAsBoolean();
        } catch (RuntimeException e) {
            cursor.deletePageResource(pageId);
            throw new IllegalStateException("page " + pageId + " of cursor " + query.getQueryMetadata().getId() + "/" + cursor.getCursorId()
                    + " was read, but the cursor's position could not be saved. Ask for the next page again: it is page " + pageId
                    + ", or a later one if the position was saved after all, and then page " + pageId + " can be read by its id", e);
        }
        if (!held) {
            cursor.deletePageResource(pageId);
            throw lost(query, cursor);
        }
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

        Optional<CursorResource> cursorResource = this.resourceStore.getCursorResource(queryId, cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }

        //F35.3a: a cursor read back from the system index lists its saved pages; one resumed here (F35.3b) those and its own
        Stream<PageResource> pages = Stream.ofAll(cursorResource.get().getPageResources());
        if (cursorResource.get().isRestored() || cursorResource.get().isResumed()) {
            pages = pages.appendAll(this.resourceStore.getPageResources(queryId, cursorId)).distinctBy(PageResource::getPageId);
        }
        Iterable<String> resourceUrls = pages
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

        Optional<CursorResource> cursorResource = this.resourceStore.getCursorResource(queryId, cursorId);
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
    private Provider<CursorDriver> cursorDriver;
    //endregion
}
