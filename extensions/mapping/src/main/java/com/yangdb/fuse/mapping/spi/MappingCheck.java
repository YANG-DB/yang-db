package com.yangdb.fuse.mapping.spi;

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
 * A check of an ontology and index provider against the data, before they are registered (ROADMAP F32.2). Defined
 * now so that plugins can be written against it; the engine runs checks from F32.2 on ({@code POST
 * /fuse/mapping/validate}).
 */
public interface MappingCheck {
    String name();

    default String description() {
        return "";
    }

    List<CheckResult> check(Ontology ontology, IndexProvider indexProvider, EvidenceSource evidence);

    /** one finding: an error stops registration, a warning explains */
    class CheckResult {
        public enum Severity { ERROR, WARNING, INFO }

        public String check;
        public Severity severity;
        public String element;
        public String message;

        public CheckResult() {
        }

        public CheckResult(String check, Severity severity, String element, String message) {
            this.check = check;
            this.severity = severity;
            this.element = element;
            this.message = message;
        }
    }
}
