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

/**
 * The body of {@code POST /fuse/mapping/validate} and {@code POST /fuse/mapping/register}: an ontology and its index
 * provider (a suggestion's, edited or not), or, for validate, the name of a registered pair.
 */
public class ValidateRequest {
    public Ontology ontology;
    public IndexProvider indexProvider;
    /** validate: check the pair registered under this ontology name instead */
    public String registered;
    public SuggestSettings settings = new SuggestSettings();
    /** register: register even with errors */
    public boolean force;
    /** register: initialise the ontology after registering it (default) */
    public boolean init = true;

    public ValidateRequest() {
    }

    public ValidateRequest(Ontology ontology, IndexProvider indexProvider) {
        this.ontology = ontology;
        this.indexProvider = indexProvider;
    }
}
