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
import com.yangdb.fuse.dispatcher.driver.CursorDriver;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.ContentResponse.Builder;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;

import java.util.Optional;

import static com.yangdb.fuse.model.transport.Status.*;

/**
 * Created by lior.perry on 19/02/2017.
 */
public class StandardCursorController implements CursorController<CursorController,CursorDriver> {
    //region Constructors
    @Inject
    public StandardCursorController(CursorDriver driver) {
        this.driver = driver;
    }
    //endregion

    //region CursorController Implementation
    @Override
    public ContentResponse<CursorResourceInfo> create(String queryId, CreateCursorRequest createCursorRequest) {
        final FuseError.Refusal refused = refusal(createCursorRequest);
        if (refused != null) {
            return Builder.<CursorResourceInfo>builder(CREATED, BAD_REQUEST)
                    .data(Optional.of(new CursorResourceInfo().error(refused)))
                    .successPredicate(response -> false)
                    .compose();
        }
        final Optional<CursorResourceInfo> created = driver().create(queryId, createCursorRequest);
        return Builder.<CursorResourceInfo>builder(CREATED, failureStatus(created))
                .data(created)
                .successPredicate(response -> response.getData() != null && response.getData().getError() == null)
                .compose();
    }

    /** F25: a cursor request whose fields can't be used (e.g. a rank decay above 1) is refused, 400; null when it's fine */
    public static FuseError.Refusal refusal(CreateCursorRequest request) {
        if (request == null) {
            return null;
        }
        try {
            request.validate();
            return null;
        } catch (IllegalArgumentException e) {
            return new FuseError.Refusal("Invalid cursor request", e.getMessage());
        }
    }

    /**
     * Q47: an unknown query is 404, Q46: a query without its plan is 409, F29: a refused cursor request is 400 and Q53:
     * a refused traversal budget is 422; any other failure stays 500
     */
    static Status failureStatus(Optional<CursorResourceInfo> created) {
        final FuseError error = created.isPresent() ? created.get().getError() : null;
        return error instanceof FuseError.NotFound ? NOT_FOUND :
                error instanceof FuseError.Conflict ? CONFLICT :
                StandardQueryController.refusalStatus(error, INTERNAL_SERVER_ERROR);
    }

    @Override
    public ContentResponse<StoreResourceInfo> getInfo(String queryId) {
        return Builder.<StoreResourceInfo>builder(OK, NOT_FOUND)
                .data(driver().getInfo(queryId))
                .compose();
    }

    @Override
    public ContentResponse<CursorResourceInfo> getInfo(String queryId, String cursorId) {
        return Builder.<CursorResourceInfo>builder(OK, NOT_FOUND)
                .data(driver().getInfo(queryId, cursorId))
                .compose();
    }

    @Override
    public ContentResponse<Boolean> delete(String queryId, String cursorId) {
        return Builder.<Boolean>builder(ACCEPTED, NOT_FOUND)
                .data(driver().delete(queryId, cursorId)).compose();
    }

    protected CursorDriver driver() {
        return driver;
    }
    //endregion

    @Override
    public StandardCursorController driver(CursorDriver driver) {
        this.driver = driver;
        return this;
    }

    //region Fields
    private CursorDriver driver;

    //endregion
}
