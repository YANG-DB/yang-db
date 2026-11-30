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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The suggestion while the rules build it. */
public class Draft {
    public final List<String> indices = new ArrayList<>();
    /** indices a DETECT rule has taken; later DETECT rules leave them alone */
    public final Set<String> claimed = new LinkedHashSet<>();
    public final List<DraftEntity> entities = new ArrayList<>();
    public final List<DraftRelation> relations = new ArrayList<>();
    public final List<KeyCandidate> candidates = new ArrayList<>();

    public Optional<DraftEntity> entity(String type) {
        return entities.stream().filter(e -> e.type.equals(type)).findFirst();
    }

    /** the Event entity whose documents are this index */
    public Optional<DraftEntity> eventEntityOf(String index) {
        return entities.stream().filter(e -> e.kind == DraftEntity.Kind.EVENT && e.indices.contains(index)).findFirst();
    }

    public Optional<DraftRelation> relation(String type) {
        return relations.stream().filter(r -> r.type.equals(type)).findFirst();
    }
}
