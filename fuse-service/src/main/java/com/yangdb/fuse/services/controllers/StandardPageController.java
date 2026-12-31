package com.yangdb.fuse.services.controllers;

/*-
 * #%L
 * fuse-service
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
import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.resource.PageReleasedException;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.ContentResponse.Builder;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;

import java.util.Optional;

import static com.yangdb.fuse.model.transport.ContentResponse.Builder.builder;
import static com.yangdb.fuse.model.transport.Status.*;

/**
 * Created by lior.perry on 19/02/2017.
 */
public class StandardPageController implements PageController<PageController,PageDriver> {
    //region Constructors
    @Inject
    public StandardPageController(PageDriver driver) {
        this.driver = driver;
    }
    //endregion

    //region PageController Implementation
    @Override
    public ContentResponse<PageResourceInfo> create(String queryId, String cursorId, CreatePageRequest createPageRequest) {
        try {
            final Optional<PageResourceInfo> page = driver().create(queryId, cursorId, createPageRequest.getPageSize());
            if (!page.isPresent() && !driver().getInfo(queryId, cursorId).isPresent()) {
                //Q56: no page because the query or its cursor is not there (never was, deleted or expired): 404, as
                //nextPageData answers (Q55, F12 P4); a page that fails on a cursor that is there stays 500
                return Builder.<PageResourceInfo>builder(NOT_FOUND, NOT_FOUND)
                        .data(Optional.empty())
                        .error(new FuseError.FuseErrorException(notFound(queryId, cursorId)))
                        .compose();
            }
            return Builder.<PageResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(page)
                    .compose();
        } catch (com.yangdb.fuse.dispatcher.resource.CursorInterruptedException e) {
            //F35.3a: a cursor read back after a restart has no iterator: 409 with the reason, not an empty page
            return Builder.<PageResourceInfo>builder(CONFLICT, CONFLICT)
                    .data(Optional.empty())
                    .error(e)
                    .compose();
        } catch (FuseError.FuseErrorException e) {
            //Q87: a page the engine refuses (a search on an index that does not exist): 400 with the reason
            final Status refused = StandardQueryController.refusalStatus(e.getError(), INTERNAL_SERVER_ERROR);
            if (refused == INTERNAL_SERVER_ERROR) {
                throw e;
            }
            return Builder.<PageResourceInfo>builder(refused, refused)
                    .data(Optional.empty())
                    .error(e)
                    .compose();
        } catch (RuntimeException e) {
            //F26: the cursor's traversal budget ran out (onBreach: fail): 422 naming the budget and the hop; Q53: also
            //when a cursor wrapped it
            com.yangdb.fuse.model.budget.BudgetExceededException refused = com.yangdb.fuse.model.budget.BudgetExceededException.in(e);
            if (refused == null) {
                throw e;
            }
            return Builder.<PageResourceInfo>builder(UNPROCESSABLE_ENTITY, UNPROCESSABLE_ENTITY)
                    .data(Optional.empty())
                    .error(refused)
                    .compose();
        }
    }

    /** Q56: the error of a page asked of a query or cursor that is not there */
    static FuseError.NotFound notFound(String queryId, String cursorId) {
        return new FuseError.NotFound(Query.class.getSimpleName(), "Cursor with id[" + cursorId + "] of query[" + queryId
                + "] not found in store: it never existed, was deleted or has expired; post the query again");
    }

    @Override
    public ContentResponse<PageResourceInfo> createAndFetch(String queryId, String cursorId, CreatePageRequest createPageRequest) {
        ContentResponse<PageResourceInfo> pageResourceInfoResponse = this.create(queryId, cursorId, createPageRequest);
        if (pageResourceInfoResponse.status() == BAD_REQUEST || pageResourceInfoResponse.status() == CONFLICT || pageResourceInfoResponse.status() == UNPROCESSABLE_ENTITY
                || pageResourceInfoResponse.status() == NOT_FOUND) {
            return pageResourceInfoResponse;
        }
        if (pageResourceInfoResponse.status() == INTERNAL_SERVER_ERROR) {
            return Builder.<PageResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.ofNullable(pageResourceInfoResponse.getData()))
                    .successPredicate(response -> false)
                    .compose();
        }

        ContentResponse<Object> pageDataResponse = this.getData(queryId, cursorId, pageResourceInfoResponse.getData().getResourceId());
        if (pageDataResponse.status() == INTERNAL_SERVER_ERROR) {
            return Builder.<PageResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(pageResourceInfoResponse.getData()))
                    .successPredicate(response -> false)
                    .compose();
        }

        pageResourceInfoResponse.getData().setData(pageDataResponse.getData());

        return Builder.<PageResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                .data(Optional.of(pageResourceInfoResponse.getData()))
                .compose();
    }

    @Override
    public ContentResponse<StoreResourceInfo> getInfo(String queryid, String cursorId) {
        return Builder.<StoreResourceInfo>builder(OK, NOT_FOUND)
                .data(driver().getInfo(queryid, cursorId))
                .compose();
    }

    @Override
    public ContentResponse<PageResourceInfo> getInfo(String queryId, String cursorId, String pageId) {
        try {
            return Builder.<PageResourceInfo>builder(OK, NOT_FOUND)
                    .data(driver().getInfo(queryId, cursorId, pageId))
                    .compose();
        } catch (PageReleasedException e) {
            return released(e);
        }
    }

    @Override
    public ContentResponse<Object> getData(String queryId, String cursorId, String pageId) {
        try {
            return builder(OK, NOT_FOUND)
                    .data(driver().getData(queryId, cursorId, pageId))
                    .compose();
        } catch (PageReleasedException e) {
            return released(e);
        }
    }

    @Override
    public ContentResponse<Object> format(String queryId, String cursorId, String pageId, LogicalGraphCursorRequest.GraphFormat format) {
        try {
            return builder(OK, NOT_FOUND)
                    .data(driver().format(queryId, cursorId, pageId,format))
                    .compose();
        } catch (PageReleasedException e) {
            return released(e);
        } catch (FuseError.FuseErrorException e) {
            if (!(e.getError() instanceof FuseError.Refusal)) {
                throw e;
            }
            // F48: a graph the format can't express
            return Builder.<Object>builder(BAD_REQUEST, BAD_REQUEST).data(Optional.empty()).error(e).compose();
        }
    }

    /** a page whose rows the engine no longer holds and that was not saved: 404, saying why and what to change */
    static <T> ContentResponse<T> released(PageReleasedException e) {
        return Builder.<T>builder(NOT_FOUND, NOT_FOUND)
                .data(Optional.empty())
                .error(new FuseError.FuseErrorException(new FuseError.NotFound(Query.class.getSimpleName(), e.getMessage())))
                .compose();
    }

    @Override
    public ContentResponse<Boolean> delete(String queryId, String cursorId, String pageId) {
        return ContentResponse.Builder.<Boolean>builder(ACCEPTED, NOT_FOUND)
                .data(driver().delete(queryId, cursorId, pageId))
                .compose();
    }

    protected PageDriver driver() {
        return driver;
    }
    //endregion

    //region Fields
    private PageDriver driver;

    @Override
    public StandardPageController driver(PageDriver driver) {
        this.driver = driver;
        return this;
    }
    //endregion
}
