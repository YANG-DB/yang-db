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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A check of an ontology and index provider against the data, before they are registered (ROADMAP F32.2). Checks are
 * found with {@link java.util.ServiceLoader} ({@code META-INF/services/com.yangdb.fuse.mapping.spi.MappingCheck}) and
 * all run, in name order; {@code POST /fuse/mapping/validate} returns their findings, and {@code POST
 * /fuse/mapping/register} refuses a pair with an error unless forced. A check with the name of a built-in one
 * replaces it.
 */
public interface MappingCheck {
    /** a stable name, unique among checks ({@code fields}, {@code unique-ids}, …) */
    String name();

    default String description() {
        return "";
    }

    /** the findings; none when all is well (a check may report INFO, such as counts) */
    List<CheckResult> check(CheckContext context);

    /** one finding: an error stops registration, a warning explains, info reports */
    class CheckResult {
        public enum Severity { ERROR, WARNING, INFO }

        public String check;
        public Severity severity;
        /** entity:Type, relation:Type or property:Type.name, or ontology for the whole pair */
        public String element;
        public String message;
        public Map<String, Object> facts = new LinkedHashMap<>();

        public CheckResult() {
        }

        public CheckResult(String check, Severity severity, String element, String message) {
            this.check = check;
            this.severity = severity;
            this.element = element;
            this.message = message;
        }

        public CheckResult fact(String name, Object value) {
            facts.put(name, value);
            return this;
        }
    }
}
