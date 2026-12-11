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
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Created by lior.perry on 06/03/2017.
 */
public class CursorResource implements CursorRuntimeProvision {
    /** a cursor that can return more pages */
    public static final String OPEN = "open";
    /** a cursor that returned its last page (a page shorter than asked for) */
    public static final String DONE = "done";
    /** a saved cursor whose iterator was lost (its engine task restarted or stopped) before its last page (F35.3a) */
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
        this.pageResources = new HashMap<>();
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

    public Iterable<PageResource> getPageResources() {
        return this.pageResources.values();
    }

    public Map<String, PageState> getPageStatus() {
        return pageStatus;
    }

    public Optional<PageResource> getPageResource(String pageId) {
        return Optional.ofNullable(this.pageResources.get(pageId));
    }

    public void addPageResource(String pageId, PageResource pageResource) {
        this.pageResources.put(pageId, pageResource);
        this.pageStatus.put(pageId, pageResource.getState());
    }

    public void deletePageResource(String pageId) {
        this.pageResources.remove(pageId);
        this.pageStatus.put(pageId,PageState.DELETED);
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

    /** one of {@link #OPEN}, {@link #DONE}, {@link #INTERRUPTED}, {@link #RUNNING_ELSEWHERE} */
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

    /** true for a cursor read back from the system index, which has no iterator in this engine task (F35.3a) */
    public boolean isRestored() {
        return restored;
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
    private Cursor cursor;
    private Date timeCreated;
    private volatile String state = OPEN;
    private boolean restored;
    private BudgetScope budgetScope;

    private Map<String, PageResource> pageResources;
    private Map<String, PageState> pageStatus;
    //
    private AtomicInteger pageSequence = new AtomicInteger();

    //endregion
}
