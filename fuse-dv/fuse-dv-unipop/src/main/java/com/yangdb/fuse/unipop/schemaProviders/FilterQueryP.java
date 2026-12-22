package com.yangdb.fuse.unipop.schemaProviders;

/*-
 * #%L
 * fuse-dv-unipop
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

import org.apache.tinkerpop.gremlin.process.traversal.P;

import java.util.function.BiPredicate;

/**
 * ROADMAP F51.1: the query of a Filter entity, carried in a vertex schema's constraint as
 * {@code has(HasKeys.FILTER_QUERY, FilterQueryP.of(query))}. The value is an OpenSearch query parsed once, when the
 * schema is built; {@code FilterQueryTranslator} adds it to the search as it is, in filter context. It is not a
 * comparison, so no other translator reads it as a term.
 */
public class FilterQueryP extends P<org.opensearch.index.query.QueryBuilder> {
    /** the predicate: never evaluated in memory, the query runs in OpenSearch */
    public enum Filter implements BiPredicate<Object, Object> {
        QUERY;

        @Override
        public boolean test(Object element, Object query) {
            throw new UnsupportedOperationException("a filter query is evaluated by OpenSearch, not in memory");
        }
    }

    public FilterQueryP(org.opensearch.index.query.QueryBuilder query) {
        super((BiPredicate) Filter.QUERY, query);
    }

    public static FilterQueryP of(org.opensearch.index.query.QueryBuilder query) {
        return new FilterQueryP(query);
    }

    public static boolean is(P<?> predicate) {
        return predicate != null && predicate.getBiPredicate() == Filter.QUERY;
    }

    @Override
    public P<org.opensearch.index.query.QueryBuilder> negate() {
        throw new UnsupportedOperationException("a filter query is not negated");
    }

    @Override
    public String toString() {
        return "filterQuery(" + getValue() + ")";
    }
}
