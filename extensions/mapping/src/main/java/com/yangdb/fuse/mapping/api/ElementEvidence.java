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
 * Why an element of the draft is there. {@code element} names it: {@code entity:Airport},
 * {@code relation:DepartsFrom}, {@code property:Airport.city}. {@code facts} are the numbers behind the decision
 * (distinct values, coverage, the share of determined keys), for the user and for the checks.
 */
public class ElementEvidence {
    public String element;
    public Confidence confidence;
    public String reason;
    /** the rule that made the decision */
    public String rule;
    public Map<String, Object> facts = new LinkedHashMap<>();

    public ElementEvidence() {
    }

    public ElementEvidence(String element, Confidence confidence, String reason, String rule, Map<String, Object> facts) {
        this.element = element;
        this.confidence = confidence;
        this.reason = reason;
        this.rule = rule;
        if (facts != null) this.facts.putAll(facts);
    }
}
