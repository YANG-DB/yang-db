package com.yangdb.fuse.unipop.controller.search.translation;

/*-
 * #%L
 * fuse-dv-unipop
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.yangdb.fuse.unipop.controller.search.AggregationBuilder;
import com.yangdb.fuse.unipop.controller.search.QueryBuilder;
import com.yangdb.fuse.unipop.controller.utils.CollectionUtil;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.unipop.process.predicate.Text;

import java.util.List;

/**
 * Created by Roman on 18/05/2017.
 */
public class TextQueryTranslator implements PredicateQueryTranslator {
    //region PredicateQueryTranslator Implementation
    @Override
    public QueryBuilder translate(QueryBuilder queryBuilder, AggregationBuilder aggregationBuilder, String key, P<?> predicate) {
        Text.TextPredicate text = (Text.TextPredicate)predicate.getBiPredicate();
        Text.TextPredicate positive = POSITIVE.get(text);
        if (positive != null) {
            // a negated text predicate (not contains, not starts with, not match, fuzzy ne ...): the positive query
            // inside a must_not (KNOWN_ISSUES Q27)
            queryBuilder.push().bool().mustNot();
            translate(queryBuilder, aggregationBuilder, key, new P(positive, predicate.getValue()));
            queryBuilder.pop();
            return queryBuilder;
        }
        switch (text) {
            case KNN:
                // F16: the k nearest neighbours of a vector, OpenSearch k-NN
                queryBuilder.push().knn(key,
                        com.yangdb.fuse.model.query.properties.constraint.KnnValue.vector(predicate.getValue()),
                        com.yangdb.fuse.model.query.properties.constraint.KnnValue.k(predicate.getValue())).pop();
                break;

            case FUZZY:
                if (Iterable.class.isAssignableFrom(predicate.getValue().getClass())) {
                    queryBuilder.push().bool().should();
                    ((Iterable)predicate.getValue()).forEach(value -> queryBuilder.push().fuzzy(key, value).pop());
                    queryBuilder.pop();
                } else {
                    queryBuilder.push().fuzzy(key, predicate.getValue()).pop();
                }
                break;

            case PREFIX:
                List<String> prefixes = CollectionUtil.listFromObjectValue(predicate.getValue());
                switch (prefixes.size()) {
                    case 0:
                        break;
                    case 1:
                        queryBuilder.push().prefix(key, prefixes.get(0)).pop();
                        break;
                    default:
                        queryBuilder.bool().should();
                        prefixes.forEach(prefix -> queryBuilder.push().prefix(key, prefix).pop());
                        queryBuilder.pop();
                }
                break;

            case REGEXP:
                List<String> regexs = CollectionUtil.listFromObjectValue(predicate.getValue());
                switch (regexs.size()) {
                    case 0:
                        break;
                    case 1:
                        queryBuilder.push().regexp(key, regexs.get(0)).pop();
                        break;
                    default:
                        queryBuilder.push().bool().should();
                        regexs.forEach(regex ->  queryBuilder.push().regexp(key, regex).pop());
                        queryBuilder.pop();
                }
                break;

            case LIKE:
                if (Iterable.class.isAssignableFrom(predicate.getValue().getClass())) {
                    queryBuilder.push().bool().should();
                    // ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().wildcardScript(key, likeValue.toString()).pop());// - ES 5 wildcard script
                    ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().wildcard(key, likeValue.toString()).pop());
                    queryBuilder.pop();
                } else {
                    //queryBuilder.push().wildcardScript(key, predicate.getValue().toString()).pop(); // - ES 5 wildcard script
                    queryBuilder.push().wildcard(key, predicate.getValue().toString()).pop();
                }
                break;

            case MATCH:
                if (Iterable.class.isAssignableFrom(predicate.getValue().getClass())) {
                    queryBuilder.push().bool().should();
                    // ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().wildcardScript(key, likeValue.toString()).pop());// - ES 5 wildcard script
                    ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().match(key, likeValue.toString()).pop());
                    queryBuilder.pop();
                } else {
                    //queryBuilder.push().wildcardScript(key, predicate.getValue().toString()).pop(); // - ES 5 wildcard script
                    queryBuilder.push().match(key, predicate.getValue().toString()).pop();
                }
                break;
            case MATCH_PHRASE:
                if (Iterable.class.isAssignableFrom(predicate.getValue().getClass())) {
                    queryBuilder.push().bool().should();
                    // ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().wildcardScript(key, likeValue.toString()).pop());// - ES 5 wildcard script
                    ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().matchPhrase(key, likeValue.toString()).pop());
                    queryBuilder.pop();
                } else {
                    //queryBuilder.push().wildcardScript(key, predicate.getValue().toString()).pop(); // - ES 5 wildcard script
                    queryBuilder.push().matchPhrase(key, predicate.getValue().toString()).pop();
                }
                break;

                case QUERY_STRING:
                if (Iterable.class.isAssignableFrom(predicate.getValue().getClass())) {
                    queryBuilder.push().bool().should();
                    // ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().wildcardScript(key, likeValue.toString()).pop());// - ES 5 wildcard script
                    ((Iterable)predicate.getValue()).forEach(likeValue -> queryBuilder.push().queryString(key, likeValue.toString()).pop());
                    queryBuilder.pop();
                } else {
                    //queryBuilder.push().wildcardScript(key, predicate.getValue().toString()).pop(); // - ES 5 wildcard script
                    queryBuilder.push().queryString(key, predicate.getValue().toString()).pop();
                }
                break;
        }

        return queryBuilder;
    }

    private static final java.util.Map<Text.TextPredicate, Text.TextPredicate> POSITIVE = java.util.Map.of(
            Text.TextPredicate.UNPREFIX, Text.TextPredicate.PREFIX,
            Text.TextPredicate.UNLIKE, Text.TextPredicate.LIKE,
            Text.TextPredicate.UNMATCH, Text.TextPredicate.MATCH,
            Text.TextPredicate.UNMATCH_PHRASE, Text.TextPredicate.MATCH_PHRASE,
            Text.TextPredicate.UNREGEXP, Text.TextPredicate.REGEXP,
            Text.TextPredicate.UNFUZZY, Text.TextPredicate.FUZZY,
            Text.TextPredicate.UN_QUERY_STRING, Text.TextPredicate.QUERY_STRING);

    @Override
    public boolean test(String key, P<?> predicate) {
        return (predicate != null) && (predicate.getBiPredicate() instanceof Text.TextPredicate);
    }
    //endregion
}
