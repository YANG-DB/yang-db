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

import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;

import java.util.List;

/**
 * The mapping assistant (ROADMAP F32): suggests an ontology and an index provider for existing indices, and checks a
 * pair against the data. The REST routes, the CLI and the page all go through this interface.
 */
public interface MappingAssistant {
    /** a draft for the request's indices, with its evidence; reads the indices, changes nothing */
    Suggestion suggest(SuggestRequest request);

    /** the installed checks' findings for the pair; reads the indices, changes nothing (F32.2) */
    ValidationReport validate(Ontology ontology, IndexProvider indexProvider, SuggestSettings settings);

    /** the rules, namers, checks and recommenders installed, in the order they run */
    List<PluginInfo> plugins();
}
