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

import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.search.AggregationBuilder;
import com.yangdb.fuse.unipop.controller.search.QueryBuilder;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.util.ConnectiveP;
import org.apache.tinkerpop.gremlin.structure.Graph;
import org.unipop.process.predicate.Text;

import java.util.EnumSet;
import java.util.Set;

/**
 * Created by Roman on 18/05/2017.
 */
public class HiddenQueryTranslator extends CompositeQueryTranslator {
    //region Constructors
    public HiddenQueryTranslator(Iterable<PredicateQueryTranslator> translators) {
        super(translators);
    }

    public HiddenQueryTranslator(PredicateQueryTranslator...translators) {
        super(translators);
    }
    //endregion

    //region Override Methods
    @Override
    public QueryBuilder translate(QueryBuilder queryBuilder, AggregationBuilder aggregationBuilder, String key, P<?> predicate) {
        String plainKey = Graph.Hidden.isHidden(key) ? Graph.Hidden.unHide(key) : key;
        String newKey;

        switch (plainKey) {
            case "id":
                newKey = comparesWholeIds(predicate) ? GlobalConstants._ID : GlobalConstants.ID;
                break;

            case "label":
                newKey = "type";
                break;

            default:
                newKey = plainKey;
        }

        return super.translate(queryBuilder, aggregationBuilder, newKey, predicate);
    }
    //endregion

    //region Private Methods
    /**
     * KNOWN_ISSUES Q90: OpenSearch finds whole ids (=, IN, match) and existence on the document {@code _id}, but refuses
     * range, prefix, wildcard, regular-expression and fuzzy queries there. Those search the {@code id} field, where the
     * loaders store the same value.
     */
    private static boolean comparesWholeIds(P<?> predicate) {
        if (predicate instanceof ConnectiveP) {
            return ((ConnectiveP<?>) predicate).getPredicates().stream().allMatch(HiddenQueryTranslator::comparesWholeIds);
        }
        Object operator = predicate == null ? null : predicate.getBiPredicate();
        return !(operator instanceof Text.TextPredicate && PARTIAL.contains(operator))
                && !(operator instanceof Compare && operator != Compare.eq && operator != Compare.neq);
    }
    //endregion

    //region Fields
    private static final Set<Text.TextPredicate> PARTIAL = EnumSet.of(
            Text.TextPredicate.PREFIX, Text.TextPredicate.UNPREFIX, Text.TextPredicate.LIKE, Text.TextPredicate.UNLIKE,
            Text.TextPredicate.REGEXP, Text.TextPredicate.UNREGEXP, Text.TextPredicate.FUZZY, Text.TextPredicate.UNFUZZY);
    //endregion
}
