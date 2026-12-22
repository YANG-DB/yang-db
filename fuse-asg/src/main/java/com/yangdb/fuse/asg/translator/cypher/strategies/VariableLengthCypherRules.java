package com.yangdb.fuse.asg.translator.cypher.strategies;

/*-
 * #%L
 * fuse-asg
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

import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opencypher.v9_0.ast.Return;
import org.opencypher.v9_0.ast.ReturnItem;
import org.opencypher.v9_0.expressions.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.yangdb.fuse.asg.translator.cypher.strategies.ShortestPathCypherRules.error;
import static scala.collection.JavaConverters.asJavaCollectionConverter;

/**
 * F2.2 (docs/revival/F2_2_VARIABLE_PATHS.md section 1): which variable-length relationships {@code [:T*n..m]} outside
 * {@code shortestPath(...)} are translated, and the refusals of every other form. All checks run before anything is
 * translated; the translator then emits the relationship as one hop marked with n..m ({@link AsgVariableLength}).
 */
public final class VariableLengthCypherRules {

    private VariableLengthCypherRules() {
    }

    /** The checked variable-length relationship: its bounds n..m. */
    public static final class Form {
        public final RelationshipPattern relationship;
        public final int minHops;
        public final int maxHops;

        Form(RelationshipPattern relationship, int minHops, int maxHops) {
            this.relationship = relationship;
            this.minHops = minHops;
            this.maxHops = maxHops;
        }
    }

    /**
     * Checks the variable-length relationships of a MATCH (outside {@code shortestPath(...)}).
     *
     * @param parts   the MATCH's pattern parts
     * @param where   the MATCH's WHERE expression, if any
     * @param aReturn the query's RETURN, if any
     * @param maxHops the engine maximum ({@link AsgVariableLength#MAX_HOPS_KEY})
     * @return the one variable-length relationship, or empty when the MATCH has none
     */
    public static Optional<Form> check(Collection<PatternPart> parts, Optional<Expression> where, Optional<Return> aReturn,
                                       int maxHops) {
        PatternPart holder = null;
        RelationshipPattern relationship = null;
        for (PatternPart part : parts) {
            for (RelationshipPattern r : relationships(part.element())) {
                if (r.length().isEmpty()) continue;
                if (relationship != null) {
                    throw error("Two variable-length relationships in one MATCH are not supported yet (F2.2 phase 2): "
                            + "keep one, and write the other's hops out");
                }
                holder = part;
                relationship = r;
            }
        }
        if (relationship == null) return Optional.empty();

        final int[] bounds = bounds(relationship, maxHops);
        if (relationship.types().size() != 1) {
            throw error("Variable-length relationships need exactly one relationship type, such as [:T*1..3]: "
                    + "untyped [*1..3] and type unions [:A|B*1..3] are not supported yet");
        }

        final Set<String> filtered = ShortestPathCypherRules.whereVariables(where);
        if (nodes(holder.element()).stream().noneMatch(node -> ShortestPathCypherRules.isAnchored(node, filtered))) {
            throw error("Variable-length relationships need a label and a filter on at least one node of their "
                    + "pattern: give one node both, usually an end, such as (a:Person {name: 'x'}) or (a:Person) "
                    + "WHERE a.name = 'x'");
        }

        if (relationship.variable().nonEmpty()) {
            final String r = relationship.variable().get().name();
            if (filtered.contains(r) || returned(aReturn).contains(r)) {
                throw notSupported("the relationship variable '" + r + "' in WHERE or RETURN (it binds a list of "
                        + "relationships; name the path, p = (a)-[" + r + "*..]-(b), and RETURN p)");
            }
        }
        if (holder instanceof NamedPatternPart && filtered.contains(((NamedPatternPart) holder).variable().name())) {
            throw notSupported("a WHERE filter on the path variable '" + ((NamedPatternPart) holder).variable().name() + "'");
        }
        return Optional.of(new Form(relationship, bounds[0], bounds[1]));
    }

    public static FuseError.FuseErrorException notSupported(String what) {
        return error(what + " is not supported with variable-length relationships");
    }

    /** n and m of {@code *n..m}; {@code *..m} is {@code *1..m}, {@code *n} is {@code *n..n} */
    private static int[] bounds(RelationshipPattern relationship, int maxHops) {
        final String key = AsgVariableLength.MAX_HOPS_KEY;
        final scala.Option<Range> length = relationship.length().get();
        if (length.isEmpty() || length.get().upper().isEmpty()) {
            throw error(String.format("Variable-length relationships need an upper bound: [:T*n..m] with m <= %d (%s), "
                    + "such as [:T*1..3]; [*] and [*n..] are not supported", maxHops, key));
        }
        final Range range = length.get();
        final long m = range.upper().get().value();
        final long n = range.lower().isEmpty() ? 1L : range.lower().get().value();
        if (n == 0) {
            throw error("Zero-length relationships [*0..m] are not supported yet (F2.2 phase 2): start at 1, such as "
                    + "[:T*1..3]");
        }
        if (m > maxHops) {
            throw error(String.format("Variable-length length m=%d is over the engine maximum %d (%s)", m, maxHops, key));
        }
        if (n > m) {
            throw error(String.format("Variable-length bounds [*%d..%d] match nothing: the lower bound is over the "
                    + "upper bound", n, m));
        }
        return new int[]{(int) n, (int) m};
    }

    private static List<RelationshipPattern> relationships(PatternElement element) {
        final List<RelationshipPattern> found = new ArrayList<>();
        if (element instanceof RelationshipChain) {
            found.addAll(relationships(((RelationshipChain) element).element()));
            found.add(((RelationshipChain) element).relationship());
        }
        return found;
    }

    private static List<NodePattern> nodes(PatternElement element) {
        final List<NodePattern> found = new ArrayList<>();
        if (element instanceof NodePattern) found.add((NodePattern) element);
        if (element instanceof RelationshipChain) {
            found.addAll(nodes(((RelationshipChain) element).element()));
            found.add(((RelationshipChain) element).rightNode());
        }
        return found;
    }

    /**
     * the variables the RETURN items read. {@code RETURN *} reads none by name: like {@code RETURN p}, it returns the
     * whole path, so a named variable-length relationship comes back as the path's relationships (PR 4).
     */
    private static Set<String> returned(Optional<Return> aReturn) {
        final Set<String> names = new java.util.HashSet<>();
        aReturn.ifPresent(r -> {
            for (ReturnItem item : asJavaCollectionConverter(r.returnItems().items()).asJavaCollection()) {
                for (LogicalVariable v : asJavaCollectionConverter(item.expression().dependencies()).asJavaCollection()) {
                    names.add(v.name());
                }
            }
        });
        return names;
    }
}
