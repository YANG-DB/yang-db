package com.yangdb.fuse.unipop.controller.common;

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

import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.unipop.query.StepDescriptor;
import org.unipop.query.search.SearchVertexQuery;

import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * F26: runs a controller's search under the cursor's traversal budget ({@link BudgetScope}). Callers check
 * {@link BudgetScope#current()} themselves and call this only when it is not null. The counting is done on the lazy
 * results as they are read, so a hop that passes a limit stops reading (no more scroll pages are fetched) and no
 * request is added.
 */
public final class BudgetedSearch {
    private BudgetedSearch() {
    }

    /**
     * a hop: the frontier (the query's vertices) is counted before the search is sent, and each relationship read is
     * counted against the frontier node it leaves. A stopped (truncated) traversal sends nothing.
     */
    public static Iterator<Edge> edges(BudgetScope scope, SearchVertexQuery query, Supplier<Iterator<Edge>> search) {
        String hop = hop(query.getStepDescriptor());
        List<Vertex> vertices = query.getVertices();
        if (!scope.enter(hop, vertices.size())) {
            return Collections.emptyIterator();
        }
        Set<Object> frontier = new HashSet<>();
        for (Vertex vertex : vertices) {
            frontier.add(key(vertex));
        }
        return scope.edges(hop, search.get(), edge -> from(edge, frontier));
    }

    /** the elements a step starts from, each counted as a node reached. A stopped traversal sends nothing. */
    public static <E extends Element> Iterator<E> nodes(BudgetScope scope, StepDescriptor descriptor,
                                                        Supplier<Iterator<E>> search) {
        String hop = hop(descriptor);
        if (!scope.enter(hop, 0)) {
            return Collections.emptyIterator();
        }
        return scope.nodes(hop, search.get());
    }

    /**
     * Q67: what a logging search wrapper answers for a failed search. A budget refusal goes on to the caller (422): the
     * frontier is checked before the search is sent, inside the wrapper, which answered it with an empty hop (HTTP 201,
     * rows missing, no flag). Any other failure keeps its old answer, {@code empty}.
     */
    public static <T> T emptyUnlessRefused(Exception ex, T empty) {
        BudgetExceededException refusal = BudgetExceededException.in(ex);
        if (refusal != null) {
            throw refusal;
        }
        return empty;
    }

    /**
     * Q69: a search of a step with no limit of its own ({@code builder.isCapped()}) reads at most the engine's cap
     * ({@code opensearch.default_search_size}). Reading past it with rows left does what the budget of the page call
     * running now says ({@code onBreach}); without a budget it is refused, as {@code fail} is the default. Before this
     * the search ended at the cap with no flag.
     * <p>
     * Q73: a limit the query asked for that the engine lowered ({@code builder.isLowered()}, {@code
     * opensearch.max_search_size}) returns its rows, flagged when rows were left out, whatever {@code onBreach} says.
     * A limit the engine kept ends the search in silence: that is the answer's size.
     */
    public static void capAtScanLimit(SearchHitScrollIterable hits, SearchBuilder builder, StepDescriptor descriptor) {
        if (!builder.isCapped() && !builder.isLowered()) {
            return;
        }
        BudgetScope scope = BudgetScope.current();
        long limit = builder.getLimit();
        String hop = hop(descriptor);
        if (builder.isLowered()) {
            hits.onLimitPassed(() -> flagLowered(scope, limit, hop));
            return;
        }
        hits.onLimitPassed(() -> {
            if (scope == null) {
                throw new BudgetExceededException(new BudgetBreach(BudgetBreach.SCAN_LIMIT, limit, hop));
            }
            scope.breached(BudgetBreach.SCAN_LIMIT, limit, hop);
        });
    }

    /** Q73: the engine's cap lowered the query's limit to {@code limit} and rows were left out */
    public static void flagLowered(BudgetScope scope, long limit, StepDescriptor descriptor) {
        flagLowered(scope, limit, hop(descriptor));
    }

    private static void flagLowered(BudgetScope scope, long limit, String hop) {
        if (scope != null) {
            scope.flag(BudgetBreach.LIMIT_CAP, limit, hop);
        }
    }

    /** the step's pattern tag (as the profile names it), else its description, else {@code ?} */
    static String hop(StepDescriptor descriptor) {
        String label = ProfiledSearch.label(descriptor);
        if (label != null) {
            return label;
        }
        return descriptor != null && descriptor.getDescription().isPresent() ? descriptor.getDescription().get() : "?";
    }

    /** the frontier end of a relationship: its out vertex when that one was expanded, else its in vertex */
    static Object from(Edge edge, Set<Object> frontier) {
        Object out = key(edge.outVertex());
        return frontier.contains(out) ? out : key(edge.inVertex());
    }

    /** ids are unique per type only (Q36): a node is its type and id */
    private static Object key(Vertex vertex) {
        return vertex.label() + ":" + vertex.id();
    }
}
