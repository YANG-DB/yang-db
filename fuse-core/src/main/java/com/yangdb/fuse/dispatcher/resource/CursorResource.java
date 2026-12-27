package com.yangdb.fuse.dispatcher.resource;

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



import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.dispatcher.profile.QueryProfileInfo;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;

import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Created by lior.perry on 06/03/2017.
 */
public class CursorResource implements CursorRuntimeProvision {
    /** a cursor that can return more pages */
    public static final String OPEN = "open";
    /** a cursor that returned its last page ({@link Cursor#isExhausted}) */
    public static final String DONE = "done";
    /** a projection that ended before its last row: rows may be missing, and it does not go on (F35.3b) */
    public static final String FAILED = "failed";
    /**
     * a saved cursor whose iterator was lost (its engine task restarted or stopped) before its last page (F35.3a); one
     * with a {@link #getPosition()} continues when it is asked for its next page (F35.3b)
     */
    public static final String INTERRUPTED = "interrupted";
    /** a saved cursor whose iterator another engine task holds, and served within the lease time (F35.3a) */
    public static final String RUNNING_ELSEWHERE = "running_elsewhere";

    /**
     * a cursor read back from the system index (F35.3a): it has no iterator, so it serves only its saved pages
     */
    public static CursorResource restored(String cursorId, CreateCursorRequest cursorRequest, long timeCreated, String state) {
        CursorResource resource = new CursorResource(cursorId, null, null, cursorRequest);
        resource.timeCreated = new Date(timeCreated);
        resource.state = state;
        resource.restored = true;
        return resource;
    }

    //region Constructors
    public CursorResource(String cursorId, Cursor cursor, QueryProfileInfo profileInfo, CreateCursorRequest cursorRequest) {
        this.cursorId = cursorId;
        this.profileInfo = profileInfo;
        //in the order the pages were made: the oldest page's rows are released first
        this.pageResources = new LinkedHashMap<>();
        this.pageStatus = new HashMap<>();
        this.cursor = cursor;
        this.cursorRequest = cursorRequest;
        this.timeCreated = new Date(System.currentTimeMillis());
    }

        //endregion

    //region Public Methods
    public String getCursorId() {
        return this.cursorId;
    }

    public Date getTimeCreated() {
        return this.timeCreated;
    }

    public synchronized Iterable<PageResource> getPageResources() {
        return new java.util.ArrayList<>(this.pageResources.values());
    }

    public Map<String, PageState> getPageStatus() {
        return pageStatus;
    }

    /** the page, also one whose rows were released ({@link PageResource#isReleased()}) */
    public synchronized Optional<PageResource> getPageResource(String pageId) {
        return Optional.ofNullable(this.pageResources.get(pageId));
    }

    public synchronized void addPageResource(String pageId, PageResource pageResource) {
        this.pageResources.put(pageId, pageResource);
        this.pageStatus.put(pageId, pageResource.getState());
    }

    public synchronized void deletePageResource(String pageId) {
        this.pageResources.remove(pageId);
        this.pageStatus.put(pageId,PageState.DELETED);
    }

    /**
     * releases the rows of the oldest pages until the rows still held, over all pages but the newest, come to no more
     * than {@code maxBytes} (bytes of JSON, {@link PageResource#getDataBytes()}). The newest page is always held: the
     * request that made it answers with it, and a composite query reads its inner query's newest page. A page whose
     * size is unknown counts as over any limit. A negative limit keeps every page (the behaviour before 0.19).
     *
     * @return how many pages had their rows released
     */
    public synchronized int releaseOldPages(long maxBytes) {
        if (maxBytes < 0 || this.pageResources.size() < 2) return 0;
        final java.util.List<PageResource> held = new java.util.ArrayList<>();
        for (PageResource page : this.pageResources.values()) {
            if (!page.isReleased() && page.getData() != null) held.add(page);
        }
        if (held.isEmpty()) return 0;
        //the newest page is not counted and never released
        held.remove(held.size() - 1);
        long total = heldBytes(held);
        int released = 0;
        for (PageResource page : held) {
            if (total <= maxBytes) break;
            page.release();
            released++;
            //a page of unknown size was the reason for MAX_VALUE: count what is left
            total = page.getDataBytes() < 0 ? heldBytes(held) : total - page.getDataBytes();
        }
        return released;
    }

    /** the bytes of the pages in {@code pages} not yet released; a page of unknown size makes it Long.MAX_VALUE */
    private static long heldBytes(java.util.List<PageResource> pages) {
        long total = 0;
        for (PageResource page : pages) {
            if (page.isReleased()) continue;
            if (page.getDataBytes() < 0) return Long.MAX_VALUE;
            total += page.getDataBytes();
        }
        return total;
    }

    public String getNextPageId() {
        return String.valueOf(this.pageSequence.incrementAndGet());
    }

    public String getCurrentPageId() {
        return String.valueOf(this.pageSequence.get());
    }

    public String getPriorPageId() {
        return String.valueOf(this.pageSequence.get() > 0 ? this.pageSequence.get()-1 : 0);
    }

    public Cursor getCursor() {
        return cursor;
    }

    public QueryProfileInfo getProfileInfo() {
        return profileInfo;
    }

    public CreateCursorRequest getCursorRequest() {
        return this.cursorRequest;
    }

    /** one of {@link #OPEN}, {@link #DONE}, {@link #FAILED}, {@link #INTERRUPTED}, {@link #RUNNING_ELSEWHERE} */
    /** F26: the cursor's traversal budget while it runs (counts over its pages), or null before its first page */
    public BudgetScope getBudgetScope() {
        return budgetScope;
    }

    public void setBudgetScope(BudgetScope budgetScope) {
        this.budgetScope = budgetScope;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    /**
     * true once the cursor answered a page with no rows after its last rows: a client reading to the end has seen the
     * end (a page shorter than asked, but not empty, marks the cursor {@link #DONE} only)
     */
    public boolean isDrained() {
        return drained;
    }

    public void setDrained() {
        this.drained = true;
    }

    /** true for a cursor read back from the system index, which has no iterator in this engine task (F35.3a) */
    public boolean isRestored() {
        return restored;
    }

    /**
     * F35.3b: this engine task no longer holds the cursor: its iterator is dropped, the pages it returned stay. What
     * the cursor is now is in the system index, and its next page here has to take it over again.
     */
    public void surrender() {
        this.restored = true;
        this.cursor = null;
        this.lease = null;
    }

    /** F35.3b: how far a cursor on a Point in Time has read; null for a cursor that can't continue on another task */
    public CursorPosition getPosition() {
        return position;
    }

    public CursorResource withPosition(CursorPosition position) {
        this.position = position;
        return this;
    }

    /** F35.3b: the hold on the saved cursor; null when it isn't saved, or can't continue on another task */
    public CursorLease getLease() {
        return lease;
    }

    public CursorResource withLease(CursorLease lease) {
        this.lease = lease;
        return this;
    }

    /** F35.3b: the cursor goes on after {@code pages} pages that this resource does not hold: they are saved ones */
    public CursorResource resumedAfter(int pages) {
        this.pageSequence.set(pages);
        this.resumed = true;
        return this;
    }

    public boolean isResumed() {
        return resumed;
    }

    @Override
    public int getActiveScrolls() {
        return getCursor() == null ? 0 : getCursor().getActiveScrolls();
    }

    @Override
    public boolean clearScrolls() {
        //a restored cursor has no iterator, so no scrolls
        return getCursor() != null && getCursor().clearScrolls();
    }
    //endregion

    //region Fields
    private String cursorId;
    private QueryProfileInfo profileInfo;
    private CreateCursorRequest cursorRequest;
    private volatile Cursor cursor;
    private Date timeCreated;
    private volatile String state = OPEN;
    private volatile boolean restored;
    private volatile boolean resumed;
    private volatile CursorPosition position;
    private volatile CursorLease lease;
    private volatile boolean drained;
    private BudgetScope budgetScope;

    private Map<String, PageResource> pageResources;
    private Map<String, PageState> pageStatus;
    //
    private AtomicInteger pageSequence = new AtomicInteger();

    //endregion
}
