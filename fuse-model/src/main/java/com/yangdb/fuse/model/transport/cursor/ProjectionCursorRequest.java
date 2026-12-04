package com.yangdb.fuse.model.transport.cursor;

/*-
 * #%L
 * fuse-model
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.yangdb.fuse.model.transport.CreatePageRequest;

public class ProjectionCursorRequest extends CreateCursorRequest {

    public static final String CursorType = "projection";
    //region Constructors
    public ProjectionCursorRequest() {
        super(CursorType);
    }

    public ProjectionCursorRequest(CreatePageRequest createPageRequest) {
        super(CursorType, createPageRequest);
    }

    public ProjectionCursorRequest(Include include, CreatePageRequest createPageRequest) {
        super(CursorType, include, createPageRequest);
    }

    /**
     * Save the rows on a background thread and answer at once (ROADMAP F22.3): poll
     * {@code GET /fuse/query/{id}/projection/progress}. Default false: the request blocks until all rows are saved.
     */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    public boolean isAsync() {
        return async;
    }

    public void setAsync(boolean async) {
        this.async = async;
    }

    public ProjectionCursorRequest async(boolean async) {
        this.async = async;
        return this;
    }

    private boolean async = false;
}
