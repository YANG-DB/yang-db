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
 * Advice beyond whether the mapping is right (ROADMAP F32.3): index mapping changes for future indices, patterns for
 * rolling indices, good places to start queries, and how much a query will read. Recommenders run after the checks,
 * in name order, and their advice is in the validation report's {@code recommendations}; they never stop a
 * registration. Found with {@link java.util.ServiceLoader}
 * ({@code META-INF/services/com.yangdb.fuse.mapping.spi.Recommender}); one with the name of a built-in recommender
 * replaces it.
 */
public interface Recommender {
    /** a stable name, unique among recommenders ({@code index-mappings}, {@code start-points}, …) */
    String name();

    default String description() {
        return "";
    }

    /** the advice; none when there is nothing to add. The context is the checks' (cached data, settings, helpers). */
    List<Recommendation> recommend(CheckContext context);

    /** one piece of advice, about one element, with the numbers it rests on and, where it can, the change itself */
    class Recommendation {
        /** what it is about: {@code mapping} (index mappings), {@code pattern}, {@code start}, {@code size}, or a plugin's own */
        public String kind;
        public String recommender;
        /** entity:Type, relation:Type, property:Type.name, or ontology for the whole pair */
        public String element;
        public String advice;
        public Map<String, Object> facts = new LinkedHashMap<>();
        /**
         * The change, when it is one: a patch to the index provider element ({@code {"idField": "name.keyword"}}), or
         * an index template's mappings for future indices. Null when the advice is about using the mapping.
         */
        public Object change;

        public Recommendation() {
        }

        public Recommendation(String recommender, String kind, String element, String advice) {
            this.recommender = recommender;
            this.kind = kind;
            this.element = element;
            this.advice = advice;
        }

        public Recommendation fact(String name, Object value) {
            facts.put(name, value);
            return this;
        }

        public Recommendation change(Object change) {
            this.change = change;
            return this;
        }
    }
}
