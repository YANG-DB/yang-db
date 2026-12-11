package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import java.io.IOException;
import java.util.Map;

/** The few REST calls the MCP tools make; the real one is {@link HttpYangDbApi}, tests use a recording fake. */
public interface YangDbApi {
    /** GET {@code path} (e.g. {@code /fuse/catalog/ontology}) with the query parameters; returns the response body */
    String get(String path, Map<String, String> params) throws IOException;

    /** POST a JSON body to {@code path}; returns the response body */
    String post(String path, String jsonBody) throws IOException;

    /** DELETE {@code path}; returns the response body */
    String delete(String path) throws IOException;
}
