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

/**
 * A page read again after the engine released its rows (its cursor kept newer pages within
 * {@code fuse.cursor.keptPageBytes}) and with no saved copy to serve instead (it was over
 * {@code fuse.resources.pageMaxBytes}, or {@code fuse.resources.durable} is false). The page routes answer 404 with
 * this message.
 */
public class PageReleasedException extends RuntimeException {
    public PageReleasedException(String queryId, String cursorId, String pageId) {
        super("Page[" + pageId + "] of cursor[" + cursorId + "] of query[" + queryId + "] is no longer held: the engine "
                + "keeps a cursor's newest pages up to fuse.cursor.keptPageBytes of rows, and this page was not saved "
                + "(over fuse.resources.pageMaxBytes, or fuse.resources.durable is false). Read each page when it is "
                + "returned, or raise the setting");
    }
}
