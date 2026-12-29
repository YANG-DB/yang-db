package com.yangdb.fuse.executor.cursor;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import javaslang.Tuple3;

import java.util.*;

/**
 * What a Cypher {@code RETURN} lists (7.11b), read from {@link AsgQuery#getReturnSpec()}: tag -> property names
 * (empty list = the whole element). An empty spec ({@code RETURN *}, V1, GraphQL) returns everything: every method
 * then answers "yes, all", so the cursors behave exactly as before.
 */
public final class ReturnProjection {
    private final Map<String, Set<String>> pTypesByTag = new LinkedHashMap<>();
    private final Set<String> whole = new HashSet<>();

    public ReturnProjection(Map<String, List<String>> spec, Ontology.Accessor ont) {
        if (spec == null) return;
        spec.forEach((tag, props) -> {
            if (props == null || props.isEmpty()) {
                whole.add(tag);
                pTypesByTag.put(tag, Collections.emptySet());
            } else {
                final Set<String> pTypes = new LinkedHashSet<>();
                for (String p : props) {
                    pTypes.add(ont == null ? p : ont.property(p).map(com.yangdb.fuse.model.ontology.Property::getpType).orElse(p));
                }
                pTypesByTag.put(tag, pTypes);
            }
        });
    }

    public static ReturnProjection of(AsgQuery query, Ontology.Accessor ont) {
        return new ReturnProjection(query == null ? null : query.getReturnSpec(), ont);
    }

    /** true when the query has a return spec (a selective RETURN) */
    public boolean isActive() {
        return !pTypesByTag.isEmpty();
    }

    /** is the element with this tag part of the result */
    public boolean returned(String tag) {
        return !isActive() || pTypesByTag.containsKey(tag);
    }

    /** the tags of the ends of the returned relationships, out of the query's; none without a return spec (7.11b) */
    public Set<String> returnedRelationshipEnds(Collection<Tuple3<EEntityBase, Rel, EEntityBase>> relationships) {
        Set<String> ends = new HashSet<>();
        if (!isActive()) return ends;
        relationships.stream().filter(r -> returned(r._2().geteTag())).forEach(r -> {
            ends.add(r._1().geteTag());
            ends.add(r._3().geteTag());
        });
        return ends;
    }

    /** is the element returned with all its properties */
    public boolean wholeElement(String tag) {
        return !isActive() || whole.contains(tag);
    }

    /** the tags listed by the RETURN, in RETURN order */
    public Set<String> tags() {
        return pTypesByTag.keySet();
    }

    /** the listed property types of a tag (empty for a whole element) */
    public Set<String> propertyTypes(String tag) {
        return pTypesByTag.getOrDefault(tag, Collections.emptySet());
    }

    /** does the element (one tag, or the several tags one vertex matched) keep this property */
    public boolean keeps(Collection<String> tags, String pType) {
        if (!isActive()) return true;
        for (String tag : tags) {
            if (whole.contains(tag)) return true;
            if (propertyTypes(tag).contains(pType)) return true;
        }
        return false;
    }

    public boolean keeps(String tag, String pType) {
        return keeps(Collections.singleton(tag), pType);
    }
}
