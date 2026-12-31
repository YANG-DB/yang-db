package com.yangdb.fuse.mapping.api;

/*-
 * #%L
 * fuse-extension-mapping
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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The body of {@code POST /fuse/mapping/r2rml}: an R2RML or RML mapping in Turtle, the name of the ontology it becomes,
 * and which index holds each of its tables or sources (docs/revival/F48_R2RML_SUBSET.md).
 */
public class R2rmlRequest {
    public String ontology;
    /** the mapping document, Turtle */
    public String mapping;
    /** table or source name -> index name or pattern; a table without an entry is the index of the same name */
    public Map<String, String> indices = new LinkedHashMap<>();
}
