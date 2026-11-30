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
 * Advice beyond the mapping itself: index mapping changes, patterns for rolling indices, good places to start
 * queries (ROADMAP F32.3). Defined now so that plugins can be written against it; the engine runs recommenders from
 * F32.3 on.
 */
public interface Recommender {
    String name();

    default String description() {
        return "";
    }

    List<Recommendation> recommend(Ontology ontology, IndexProvider indexProvider, EvidenceSource evidence);

    class Recommendation {
        public String recommender;
        public String element;
        public String advice;

        public Recommendation() {
        }

        public Recommendation(String recommender, String element, String advice) {
            this.recommender = recommender;
            this.element = element;
            this.advice = advice;
        }
    }
}
