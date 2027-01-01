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
import com.yangdb.fuse.dispatcher.cursor.Drain;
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
import com.yangdb.fuse.model.query.QueryMetadata;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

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
        refuseUnlessContinues(queryResource.get(), cursorResource.get());
        if (!cursorResource.get().isRestored() && cursorResource.get().getLease() == null) {
            return Optional.of(drains(queryResource.get(), cursorResource.get()) ?
                    drainPage(queryResource.get(), cursorResource.get(), pageSize) :
                    nextPage(queryResource.get(), cursorResource.get(), pageSize));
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
     * instead of an empty page. A projection that failed ends on every engine task, also on the one that ran it
     */
    private void refuseUnlessContinues(QueryResource query, CursorResource saved) {
        final String queryId = query.getQueryMetadata().getId();
        if (CursorResource.FAILED.equals(saved.getState())) {
            throw new CursorInterruptedException(queryId, saved.getCursorId(), saved.getState());
        }
        if (!saved.isRestored()) return;
        final CursorPosition position = saved.getPosition();
        if (position == null || !CursorDriverBase.mayContinue(saved.getCursorRequest())) {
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
        //its rows may not be found by a search yet, so the search for those of other projections would miss them
        if (position.getFirstRow() != null && Stream.ofAll(query.getCursorResources())
                .exists(other -> other.getCursor() != null && other.getCursor().isBusy())) {
            throw CursorInterruptedException.notResumable(queryId, saved.getCursorId(),
                    "another projection of its query is running, under the same row numbers");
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
        refuseUnlessContinues(query, found.get());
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
        if (!this.resourceStore.renewCursor(query.getQueryMetadata(), cursor)) {
            throw lost(query, cursor);
        }
        if (restored) {
            //before the replay, however long: a query none of whose cursors is open may expire sooner
            query.addCursorResource(cursorId, cursor);
        }
        if (drains(query, cursor)) {
            return Optional.of(drainPage(query, cursor, pageSize));
        }
        final Runnable stopHeartbeat = this.resourceStore.keepCursorAlive(query.getQueryMetadata(), cursor);
        boolean inStep = false;
        try {
            if (restored) {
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
            throw CursorInterruptedException.notResumable(query.getQueryMetadata().getId(), cursor.getCursorId(), OTHER_ROWS);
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
     * Not between a heartbeat's reads of the lease; and once only: this task may have opened the cursor again since.
     */
    private static void surrender(QueryResource query, CursorResource cursor) {
        synchronized (cursor) {
            if (cursor.isRestored()) return;
            PointInTimes.forget(PointInTimes.cursorContext(query.getQueryMetadata().getId(), cursor.getCursorId()));
            cursor.surrender();
        }
    }

    /**
     * the cursor reads its whole query on its own, now or since an earlier page: {@link SavedDrain} saves how far it got
     * and that it ended, not its pages. One that has ended gets no drain, so it reads nothing.
     */
    private boolean drains(QueryResource query, CursorResource cursor) {
        return !CursorResource.DONE.equals(cursor.getState()) && cursor.getCursor().takeDrain(new SavedDrain(query, cursor));
    }

    /** a page of a cursor that {@link #drains}: it starts the drain, and has no rows */
    private PageResourceInfo drainPage(QueryResource query, CursorResource cursor, int pageSize) {
        final String pageId = cursor.getNextPageId();
        final CursorPosition position = cursor.getPosition();
        //run again, it reads pages of the size it had: the digest is over the rows of each
        final int size = position == null || position.pageSizes().isEmpty() ? withinRowCap(query, cursor, pageSize) : position.pageSizes().get(0);
        final PageResource<QueryResultBase> page = this.createResource(query, cursor, pageId, size);
        this.resourceStore.addPageResource(query.getQueryMetadata().getId(), cursor.getCursorId(), page);
        return info(query, cursor, pageId, pageSize, page);
    }

    private PageResourceInfo nextPage(QueryResource query, CursorResource cursor, int pageSize) {
        final String queryId = query.getQueryMetadata().getId();
        final String cursorId = cursor.getCursorId();
        PointInTimes.extend(PointInTimes.cursorContext(queryId, cursorId));
        //outer page id resource
        String pageId = cursor.getNextPageId();
        //create inner page resources
        createInnerPage(query, cursorId, pageSize);
        // F2.1: a capped query (shortestPath: one row) returns no more than its cap over all the cursor's pages
        final int maxRows = query.getMaxRows();
        final int size = withinRowCap(query, cursor, pageSize);
        final PageResource<QueryResultBase> pageResource = this.createResource(query, cursor, pageId, size);
        if (maxRows >= 0) query.addRowsPaged(cursorId, pageResource.getActualSize());
        //measured while serializing, stopping past the cap: a page over it is the only one this cursor keeps
        if (keptPageBytes >= 0 && pageResource.getData() != null)
            pageResource.setDataBytes(PageBytes.measure(pageResource.getData(), keptPageBytes).orElse(-1));
        //F35.3b: a page another engine task has to return now is not saved over that task's
        requireHeld(query, cursor, pageId, () -> this.resourceStore.renewCursor(query.getQueryMetadata(), cursor));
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
            requireHeld(query, cursor, pageId, () -> this.resourceStore.saveCursor(query.getQueryMetadata(), cursor));
        }
        // an exhausted cursor doesn't need its Point in Time, if any, anymore
        if (last) {
            PointInTimes.release(PointInTimes.cursorContext(queryId, cursorId));
        }

        return info(query, cursor, pageId, pageSize, pageResource);
    }

    /** the rows the cursor's next page may have */
    private static int withinRowCap(QueryResource query, CursorResource cursor, int pageSize) {
        final int maxRows = query.getMaxRows();
        return maxRows < 0 ? pageSize : Math.max(0, Math.min(pageSize, maxRows - query.getRowsPaged(cursor.getCursorId())));
    }

    private PageResourceInfo info(QueryResource query, CursorResource cursor, String pageId, int pageSize, PageResource<QueryResultBase> page) {
        return new PageResourceInfo(
                urlSupplier.resourceUrl(query.getQueryMetadata().getId(), cursor.getCursorId(), pageId),
                pageId,
                pageSize,
                page.getActualSize(),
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

    /**
     * F35.3b: the reading of a projection. While it runs this engine task holds the cursor, when it is one that may move;
     * each page's position is saved before its rows are written, so a second run is compared with every row a first one
     * may have written. A second run writes the same documents again, from the first row on, and saves no position before
     * it has passed the first run's. This is the one place that ends such a cursor and releases its Point in Time.
     */
    private final class SavedDrain implements Drain {
        private final QueryResource query;
        private final CursorResource cursor;
        private boolean moves;
        /** where an earlier run got to */
        private CursorPosition before;
        private int pagesBefore;
        private CursorPosition reached;
        private int pagesRead;
        private Runnable stopHeartbeat = () -> { };

        private SavedDrain(QueryResource query, CursorResource cursor) {
            this.query = query;
            this.cursor = cursor;
        }

        @Override
        public void begin() {
            moves = cursor.getLease() != null;
            if (!moves) {
                resourceStore.updateCursor(query.getQueryMetadata().getId(), cursor.getCursorId(), cursor.getState());
                return;
            }
            before = cursor.getPosition();
            pagesBefore = before.pageSizes().size();
            reached = CursorPosition.start(before.getPointInTime(), before.getQueryCreated());
            stopHeartbeat = resourceStore.keepCursorAlive(query.getQueryMetadata(), cursor);
        }

        @Override
        public long firstRow(LongSupplier firstFree) {
            final Long saved = moves ? before.getFirstRow() : null;
            final long firstRow = saved == null ? firstFree.getAsLong() : saved;
            if (moves) reached = reached.withFirstRow(firstRow);
            return firstRow;
        }

        @Override
        public void read(int size, QueryResultBase page) {
            PointInTimes.extend(PointInTimes.cursorContext(query.getQueryMetadata().getId(), cursor.getCursorId()));
            if (!moves) return;
            if (page.getSize() == 0) {
                if (pagesRead < pagesBefore) throw refusal(OTHER_ROWS);
                return;
            }
            pagesRead++;
            reached = reached.after(size, page);
            if (pagesRead == pagesBefore && reached.getDigest() != before.getDigest()) throw refusal(OTHER_ROWS);
            if (pagesRead > pagesBefore) cursor.withPosition(reached);
            final QueryMetadata metadata = query.getQueryMetadata();
            if (cursor.isRestored() || !(pagesRead > pagesBefore ?
                    resourceStore.saveCursor(metadata, cursor) : resourceStore.renewCursor(metadata, cursor))) {
                throw lost(query, cursor);
            }
            if (cursor.getLease() == null) throw refusal("it was deleted");
        }

        private CursorInterruptedException refusal(String reason) {
            return CursorInterruptedException.notResumable(query.getQueryMetadata().getId(), cursor.getCursorId(), reason);
        }

        @Override
        public void end(Throwable failure) {
            stopHeartbeat.run();
            if (cursor.isRestored()) throw lost(query, cursor);
            final String queryId = query.getQueryMetadata().getId();
            final String cursorId = cursor.getCursorId();
            //deleted meanwhile, its Point in Time with it; its ids may be another cursor's now (the query posted again)
            if (resourceStore.getCursorResource(queryId, cursorId).orElse(null) != cursor) return;
            cursor.setState(failure == null ? CursorResource.DONE : CursorResource.FAILED);
            if (moves) {
                final boolean held;
                try {
                    held = resourceStore.saveCursor(query.getQueryMetadata(), cursor);
                } catch (RuntimeException e) {
                    //its rows are saved as far as they were read. Another engine task may still run it again, on its Point in Time
                    LOGGER.warn("the end of projection cursor {}/{} was not saved", queryId, cursorId, e);
                    return;
                }
                if (!held) throw lost(query, cursor);
            } else {
                resourceStore.updateCursor(queryId, cursorId, cursor.getState());
            }
            //not before its end is saved: the query expires sooner now, and its Point in Time with it
            cursor.setDrained();
            PointInTimes.release(PointInTimes.cursorContext(queryId, cursorId));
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
                //a page of a graph or graph hierarchy cursor asked for after its end has no row
                Assignment graph = result.getSize() == 0 ? Assignment.Builder.instance().build() : (Assignment) result.getAssignments().get(0);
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
    private static final Logger LOGGER = LoggerFactory.getLogger(PageDriverBase.class);
    private static final String OTHER_ROWS = "reading its query again gave other rows than the first time";
    protected ResourceStore resourceStore;
    protected final AppUrlSupplier urlSupplier;
    private long keptPageBytes = DEFAULT_KEPT_PAGE_BYTES;
    private Provider<CursorDriver> cursorDriver;
    //endregion
}
