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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The body of {@code POST /fuse/mapping/suggest}: the indices that make up the schema (names or patterns, any number),
 * the ontology's name, and optionally different thresholds.
 */
public class SuggestRequest {
    /** index names and patterns ({@code otel-v1-apm-span-*}); together they make one schema */
    public List<String> indices = new ArrayList<>();
    /** the name of the suggested ontology; derived from the indices when absent */
    public String ontology;
    /** thresholds; the defaults when absent */
    public SuggestSettings settings = new SuggestSettings();
    /**
     * Answers to a previous suggestion's alternatives: element -> option id
     * ({@code "property:Flight.Carrier": "entity"}). The same request with choices gives the draft with them applied.
     */
    public Map<String, String> choices = new LinkedHashMap<>();
    /**
     * New names, applied last: {@code "Span": "Operation"} renames a type (entity or relationship),
     * {@code "Span.serviceName": "service"} a property of an entity type. Fields keep their names; the index provider
     * maps the new names onto them.
     */
    public Map<String, String> renames = new LinkedHashMap<>();

    public SuggestRequest() {
    }

    public SuggestRequest(String ontology, List<String> indices) {
        this.ontology = ontology;
        this.indices = new ArrayList<>(indices);
    }
}
