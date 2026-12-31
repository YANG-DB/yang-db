package com.yangdb.fuse.dispatcher.resource.store;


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

import org.slf4j.MDC;

/**
 * The caller of the current request, as the API authentication filter (F1a) put it in the logging context: the user
 * name or the API key's name. Written as {@link SystemResourceKind#OWNER} on query and cursor documents. A new query
 * can't take the id of another caller's (Q120); who may read whose queries is F14.
 */
public final class ResourceOwner {
    /**
     * the MDC key the authentication filter sets for every authenticated request
     */
    public static final String MDC_KEY = "user";

    private ResourceOwner() {
    }

    /**
     * the current request's principal, or null when authentication is off or no request is in progress
     */
    public static String current() {
        return MDC.get(MDC_KEY);
    }
}
