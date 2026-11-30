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

import java.util.List;

/**
 * The mapping assistant (ROADMAP F32): suggests an ontology and an index provider for existing indices. The REST
 * routes, the CLI and the page all go through this interface.
 */
public interface MappingAssistant {
    /** a draft for the request's indices, with its evidence; reads the indices, changes nothing */
    Suggestion suggest(SuggestRequest request);

    /** the rules, namers, checks and recommenders installed, in the order they run */
    List<PluginInfo> plugins();
}
