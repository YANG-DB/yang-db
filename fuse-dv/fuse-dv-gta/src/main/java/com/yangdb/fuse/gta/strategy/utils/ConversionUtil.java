package com.yangdb.fuse.gta.strategy.utils;

/*-
 * #%L
 * fuse-dv-gta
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

import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.unipop.controller.utils.CollectionUtil;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.unipop.process.predicate.*;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;

import java.util.List;

/**
 * Created by Roman on 10/05/2017.
 */
public class ConversionUtil {
    public static <V> P<V> convertConstraint(Constraint constraint){
        List<Object> range = null;
        //exclusive or - either agg or row base constraint§
        if(constraint.isAggregation()) {
            //support count (group by) by filter predicate
            if (constraint.getCountOp() != null) {
                switch (constraint.getCountOp()) {
                    case eq:
                        return CountFilterP.eq(cast(constraint.getExpr()));
                    case ne:
                        return CountFilterP.neq(cast(constraint.getExpr()));
                    case gt:
                        return CountFilterP.gt(cast(constraint.getExpr()));
                    case le:
                        return CountFilterP.lte(cast(constraint.getExpr()));
                    case lt:
                        return CountFilterP.lt(cast(constraint.getExpr()));
                    case ge:
                        return CountFilterP.gte(cast(constraint.getExpr()));
                    case within:
                        range = CollectionUtil.listFromObjectValue(constraint.getExpr());
                        return CountFilterP.between(cast(range.get(0)), cast(range.get(1)));
                }
            }
            // support (row) filter predicate
        } else {
            if(constraint.getOp()!=null) {
                switch (constraint.getOp()) {
                    case distinct:
                        return DistinctFilterP.distinct();
                    case eq:
                        return P.eq(cast(constraint.getExpr()));
                    case ne:
                        return P.neq(cast(constraint.getExpr()));
                    case gt:
                        return P.gt(cast(constraint.getExpr()));
                    case lt:
                        return P.lt(cast(constraint.getExpr()));
                    case ge:
                        return P.gte(cast(constraint.getExpr()));
                    case le:
                        return P.lte(cast(constraint.getExpr()));
                    case inRange:
                        range = CollectionUtil.listFromObjectValue(constraint.getExpr());
                        return P.between(cast(range.get(0)), cast(range.get(1)));
                    case notInRange:
                        range = CollectionUtil.listFromObjectValue(constraint.getExpr());
                        return P.outside(cast(range.get(0)), cast(range.get(1)));
                    case inSet:
                        return P.within(CollectionUtil.listFromObjectValue(constraint.getExpr()));
                    case notInSet:
                        return P.without(CollectionUtil.listFromObjectValue(constraint.getExpr()));
                    case empty:
                        return P.not(new ExistsP<>());
                    case notEmpty:
                        return new ExistsP<>();
                    case query_string:
                        return Text.queryString((V) constraint.getExpr());
                    case match:
                        return Text.match((V) constraint.getExpr());
                    case match_phrase:
                        return Text.matchPhrase((V) constraint.getExpr());
                    case like:
                        return Text.like((V) constraint.getExpr());
                    case likeAny:
                        return Text.like((V) constraint.getExpr());
                    // the string operators match the whole value: ExactConstraintTransformationAsgStrategy points
                    // them at the keyword field; contains and ends with become wildcard patterns of the literal
                    // value (KNOWN_ISSUES Q27-Q29)
                    case startsWith:
                        return Text.prefix((V) constraint.getExpr());
                    case notStartsWith:
                        return Text.unprefix((V) constraint.getExpr());
                    case endsWith:
                        return Text.like((V) wildcard(constraint.getExpr(), "*", ""));
                    case notEndsWith:
                        return Text.unlike((V) wildcard(constraint.getExpr(), "*", ""));
                    case contains:
                        return Text.like((V) wildcard(constraint.getExpr(), "*", "*"));
                    case notContains:
                        return Text.unlike((V) wildcard(constraint.getExpr(), "*", "*"));
                    case notMatch:
                        return Text.unmatch((V) constraint.getExpr());
                    case notMatchPhrase:
                        return Text.unmatchPhrase((V) constraint.getExpr());
                    case notQueryString:
                        return Text.unQueryString((V) constraint.getExpr());
                    case fuzzyEq:
                        return Text.fuzzy((V) constraint.getExpr());
                    case fuzzyNe:
                        return Text.unfuzzy((V) constraint.getExpr());
                    case knn:
                        // F16: {vector, k}, run as an OpenSearch k-NN query
                        return Text.knn((V) constraint.getExpr());
                    default:
                        throw new RuntimeException(constraint.getOp() + " not supported constraint");
                }
            }
        }

        return null;
    }

    /**
     * A wildcard pattern matching a literal value (or each value of a list), between a prefix and a suffix: the
     * wildcard characters of the value itself ({@code *}, {@code ?}, {@code \\}) are escaped.
     */
    public static Object wildcard(Object expr, String prefix, String suffix) {
        if (expr instanceof Iterable) {
            List<Object> out = new java.util.ArrayList<>();
            ((Iterable<?>) expr).forEach(value -> out.add(wildcard(value, prefix, suffix)));
            return out;
        }
        String value = String.valueOf(expr);
        StringBuilder sb = new StringBuilder(prefix);
        for (char c : value.toCharArray()) {
            if (c == '*' || c == '?' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append(suffix).toString();
    }

    public static Direction convertDirection(Rel.Direction dir) {
        switch (dir) {
            case R:
                return Direction.OUT;
            case L:
                return Direction.IN;
            default:
                throw new IllegalArgumentException("Not Supported Relation DirectionSchema: " + dir);
        }
    }

    public static String convertDirectionGraphic(Rel.Direction dir) {
        switch (dir) {
            case R: return "-->";
            case L: return "<--";
            case RL: return "<-->";
        }

        return null;
    }

    public static <TIn, TOut> TOut cast(TIn value) {
        return (TOut)value;
    }
}
