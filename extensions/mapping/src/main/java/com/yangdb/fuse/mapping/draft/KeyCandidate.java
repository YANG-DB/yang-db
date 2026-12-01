package com.yangdb.fuse.mapping.draft;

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

import com.yangdb.fuse.mapping.api.Confidence;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A field of an Event entity's documents with repeating values: maybe the id of an entity of its own (DERIVE), to be
 * merged with others holding the same values (MERGE).
 */
public class KeyCandidate {
    public final String index;
    /** the Event entity whose documents hold the field */
    public final String ownerType;
    public final String field;
    public long distinct;
    /** documents with a value */
    public long present;
    /** the fields it determines: field -> share of key values with one value of the field */
    public Map<String, Double> dependents = new LinkedHashMap<>();
    /** a sample of its values */
    public Set<String> sample = new LinkedHashSet<>();
    public Confidence confidence;
    /** set aside by event-index: its values hardly repeat, so it is no key of its own; it may still be a link */
    public boolean setAside;
    public String reason;
    /** set by a rule that made it something else (a link, a property) */
    public boolean consumed;

    public KeyCandidate(String index, String ownerType, String field) {
        this.index = index;
        this.ownerType = ownerType;
        this.field = field;
    }

    public String source() {
        return index + "." + field;
    }
}
