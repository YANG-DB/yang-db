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

import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opencypher.v9_0.expressions.*;
import scala.Option;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static scala.collection.JavaConverters.asJavaCollectionConverter;

/**
 * F2.1 (docs/revival/F2_PATHS.md, sections 1, 4 and 6): which {@code shortestPath(...)} patterns are translated.
 * Variable-length relationships outside {@code shortestPath(...)} are checked by {@link VariableLengthCypherRules}.
 * All checks run before anything is translated.
 */
public final class ShortestPathCypherRules {
    public static final String ERROR = "Unsupported Cypher pattern";

    private ShortestPathCypherRules() {
    }

    /** The checked form {@code (a:L)-[:T*..n]-(b:L)}: its two ends and n. */
    public static final class Form {
        public final NodePattern left;
        public final RelationshipPattern relationship;
        public final NodePattern right;
        public final int hops;

        Form(NodePattern left, RelationshipPattern relationship, NodePattern right, int hops) {
            this.left = left;
            this.relationship = relationship;
            this.right = right;
            this.hops = hops;
        }
    }

    /**
     * Checks a {@code shortestPath(...)} pattern part and the WHERE clause of its MATCH.
     *
     * @param where     the MATCH's WHERE expression, if any
     * @param maxHops   the engine maximum ({@link AsgShortestPath#MAX_HOPS_KEY})
     * @param ontology  the query's ontology, for the type rule; null skips it
     */
    public static Form check(ShortestPaths part, Optional<Expression> where, int maxHops, Ontology.Accessor ontology) {
        if (!part.single()) {
            throw error("allShortestPaths() is not supported; use shortestPath()");
        }
        final PatternElement element = part.element();
        if (!(element instanceof RelationshipChain) || !(((RelationshipChain) element).element() instanceof NodePattern)) {
            throw notSupported("a pattern of more than one relationship");
        }
        final RelationshipChain chain = (RelationshipChain) element;
        final NodePattern left = (NodePattern) chain.element();
        final NodePattern right = chain.rightNode();
        final RelationshipPattern relationship = chain.relationship();

        final int hops = hops(relationship, maxHops);
        final List<String> types = asJavaCollectionConverter(relationship.types()).asJavaCollection().stream()
                .map(RelTypeName::name).collect(Collectors.toList());
        if (types.size() != 1 || relationship.variable().nonEmpty() || relationship.properties().nonEmpty()) {
            throw error("shortestPath() needs exactly one relationship type, no relationship variable and no " +
                    "relationship properties");
        }

        final String a = variable(left);
        final String b = variable(right);
        if (a != null && a.equals(b)) {
            throw new FuseError.FuseErrorException(ERROR, new FuseError.Refusal(ERROR, String.format("Cyclic patterns are not " +
                    "supported: shortestPath() from (%s) back to (%s) is a cycle. Only tree-shaped patterns can be " +
                    "matched.", a, a)));
        }
        final Set<String> filtered = whereVariables(where);
        for (String name : filtered) {
            if (!name.equals(a) && !name.equals(b)) {
                throw notSupported("a WHERE filter on '" + name + "' (only the two ends may be filtered)");
            }
        }
        anchored(left, a, filtered);
        anchored(right, b, filtered);

        final String l = label(left);
        final String type = types.get(0);
        if (!l.equals(label(right)) || (ontology != null && !joins(ontology, type, l))) {
            throw error(String.format("shortestPath() over '%s' needs both ends labelled '%s' and '%s' joining '%s' " +
                    "to '%s'", type, l, type, l, l));
        }
        return new Form(left, relationship, right, hops);
    }

    public static FuseError.FuseErrorException notSupported(String what) {
        return error(what + " is not supported with shortestPath()");
    }

    private static int hops(RelationshipPattern relationship, int maxHops) {
        final Option<Option<Range>> length = relationship.length();
        final String needs = String.format("shortestPath() needs [:T*..n] with 1 <= n <= %d (%s)", maxHops,
                AsgShortestPath.MAX_HOPS_KEY);
        if (length.isEmpty() || length.get().isEmpty()) throw error(needs);
        final Range range = length.get().get();
        if (range.upper().isEmpty()) throw error(needs);
        if (range.lower().nonEmpty() && range.lower().get().value() != 1L) throw error(needs);
        final long n = range.upper().get().value();
        if (n < 1) throw error(needs);
        if (n > maxHops) {
            throw error(String.format("shortestPath() length n=%d is over the engine maximum %d (%s)", n, maxHops,
                    AsgShortestPath.MAX_HOPS_KEY));
        }
        return (int) n;
    }

    /** the variables a WHERE expression reads; empty without a WHERE */
    static Set<String> whereVariables(Optional<Expression> where) {
        return where.map(w -> asJavaCollectionConverter(w.dependencies()).asJavaCollection()
                .stream().map(LogicalVariable::name).collect(Collectors.toSet())).orElse(java.util.Collections.emptySet());
    }

    /** a node with a label and a filter: inline properties, or its variable in {@code filtered} (the WHERE's) */
    static boolean isAnchored(NodePattern node, Set<String> filtered) {
        final String name = variable(node);
        return !node.labels().isEmpty() && (node.properties().nonEmpty() || (name != null && filtered.contains(name)));
    }

    private static void anchored(NodePattern node, String name, Set<String> filtered) {
        if (!isAnchored(node, filtered)) {
            throw error(String.format("shortestPath() needs a label and a filter on both ends; '%s' has none",
                    name == null ? "(anonymous node)" : name));
        }
        if (node.labels().size() > 1) {
            throw notSupported("a node with several labels");
        }
    }

    private static boolean joins(Ontology.Accessor ontology, String type, String label) {
        Optional<RelationshipType> relation = ontology.$relation(type);
        if (!relation.isPresent()) relation = ontology.relation(type);
        if (!relation.isPresent()) return false;
        final String eType = ontology.eType(label).orElse(label);
        final Collection<EPair> pairs = relation.get().getePairs();
        return pairs.stream().anyMatch(p -> (label.equals(p.geteTypeA()) || eType.equals(p.geteTypeA()))
                && (label.equals(p.geteTypeB()) || eType.equals(p.geteTypeB())));
    }

    private static String label(NodePattern node) {
        return node.labels().head().name();
    }

    static String variable(NodePattern node) {
        return node.variable().isEmpty() ? null : node.variable().get().name();
    }

    static FuseError.FuseErrorException error(String description) {
        return new FuseError.FuseErrorException(ERROR, new FuseError.Refusal(ERROR, description));
    }
}
