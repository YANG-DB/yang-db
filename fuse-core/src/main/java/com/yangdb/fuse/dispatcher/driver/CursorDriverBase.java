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



import com.codahale.metrics.MetricRegistry;
import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import javaslang.collection.Stream;

import java.util.Collections;
import java.util.Optional;

/**
 * Created by Roman on 12/15/2017.
 */
public abstract class CursorDriverBase implements CursorDriver {
    public static final String CONTEXT = "context";
    //region Constructors
    @Inject
    public CursorDriverBase(MetricRegistry registry, ResourceStore resourceStore, AppUrlSupplier urlSupplier) {
        this.registry = registry;
        this.resourceStore = resourceStore;
        this.urlSupplier = urlSupplier;

    }
    //endregion

    //region CursorDriver Implementation
    @Override
    public Optional<CursorResourceInfo> create(String queryId, CreateCursorRequest cursorRequest) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
                //Q47: 404 with the reason (it was a NullPointerException, so 500)
                return Optional.of(new CursorResourceInfo().error(
                        new FuseError.NotFound(Query.class.getSimpleName(), "query " + queryId + " not found: it never existed, was deleted or has expired; post the query again")));
        }
        if (queryResource.get().isRestored() && !queryResource.get().hasExecutionPlan()) {
            //Q46: read back without its plan (saved before F35.3b, or a plan that isn't saved), a cursor would be built on an empty plan
            return Optional.of(new CursorResourceInfo().error(
                    new FuseError.Conflict(Query.class.getSimpleName(), "the plan of query " + queryId
                            + " is not available after a restart or on another engine task; post the query again to run it")));
        }
        //outer query cursor id
        String cursorId = queryResource.get().getNextCursorId();
        //inner cursors for inner queries
        createInnerCursor(queryResource.get(),cursorRequest);
        CursorResource resource;
        try {
            resource = this.createResource(queryResource.get(), cursorId, cursorRequest);
        } catch (FuseError.FuseErrorException e) {
            //F29: a cursor request the engine refuses (a bad neighbourhood request) is the caller's error: 400
            if (e.getError() instanceof FuseError.Refusal) {
                return Optional.of(new CursorResourceInfo().error(e.getError()));
            }
            throw e;
        }
        //F35.3b: a query read back with its plan is kept in this engine task, so the new cursor's iterator is found again
        if (queryResource.get().isRestored()) {
            this.resourceStore.keepQueryResource(queryResource.get());
        }
        this.resourceStore.addCursorResource(queryId, resource);

        return Optional.of(new CursorResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId),
                cursorId,
                cursorRequest,
                urlSupplier.pageStoreUrl(queryId, cursorId)));
    }

    private void createInnerCursor(QueryResource query, CreateCursorRequest cursorRequest) {
        Iterable<QueryResource> innerQueryResources = query.getInnerQueryResources();
        innerQueryResources.forEach(innerQuery->{
            create(innerQuery.getQueryMetadata().getId(),cursorRequest);
        });
    }

    @Override
    public Optional<StoreResourceInfo> getInfo(String queryId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Iterable<String> resourceUrls = Stream.ofAll(queryResource.get().getCursorResources())
                .sortBy(CursorResource::getTimeCreated)
                .map(CursorResource::getCursorId)
                .map(cursorId -> this.urlSupplier.resourceUrl(queryId, cursorId))
                .toJavaList();

        return Optional.of(new StoreResourceInfo(this.urlSupplier.cursorStoreUrl(queryId),queryId, resourceUrls));
    }

    @Override
    public Optional<CursorResourceInfo> getInfo(String queryId, String cursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }

        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }

        //F35.3a: a cursor read back from the system index has no profile, and its last page is its newest saved one
        final String currentPageId = cursorResource.get().isRestored() ?
                Stream.ofAll(resourceStore.getPageResources(queryId, cursorId)).map(PageResource::getPageId).lastOption().getOrElse("0") :
                cursorResource.get().getCurrentPageId();
        return Optional.of(new CursorResourceInfo(
                urlSupplier.resourceUrl(queryId, cursorId),
                cursorId,
                cursorResource.get().getCursorRequest(),
                cursorResource.get().getProfileInfo() == null ? null :
                        cursorResource.get().getProfileInfo().infoData(cursorResource.get().getCursorRequest()),
                urlSupplier.pageStoreUrl(queryId, cursorId),
                resourceStore.getPageResource(queryId,cursorId,currentPageId).isPresent() ?
                        Collections.singletonList(
                                pageDriver.getInfo(queryId,cursorId,currentPageId).get()) :
                        Collections.EMPTY_LIST
                ).withState(cursorResource.get().getState()));
    }


    @Override
    public Optional<Boolean> delete(String queryId, String cursorId) {
        Optional<QueryResource> queryResource = this.resourceStore.getQueryResource(queryId);
        if (!queryResource.isPresent()) {
            return Optional.empty();
        }
        //try delete inner cursors
        queryResource.get().getInnerQueryResources().forEach(inner->delete(inner.getQueryMetadata().getId(),cursorId));
        Optional<CursorResource> cursorResource = queryResource.get().getCursorResource(cursorId);
        if (!cursorResource.isPresent()) {
            return Optional.empty();
        }
        //remove any existing underlying open scrolls (a cursor read back from the system index has none)
        cursorResource.get().clearScrolls();
        //delete outer cursor
        queryResource.get().deleteCursorResource(cursorId);
        //and its saved copy and pages (F35.3a), so it isn't listed again after a restart
        resourceStore.deleteCursorResource(queryId, cursorId);
        return Optional.of(true);
    }


    //endregion

    //region Protected Abstract Methods
    protected abstract CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest);
    //endregion

    //region Fields
    protected PageDriver pageDriver;
    protected MetricRegistry registry;
    protected ResourceStore resourceStore;
    protected AppUrlSupplier urlSupplier;
    //endregion
}
