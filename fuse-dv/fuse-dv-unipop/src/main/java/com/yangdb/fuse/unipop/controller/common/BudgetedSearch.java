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
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.opensearch.action.search.SearchResponse;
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

    /**
     * F18: the response of a search, as it is; under an aggregate, one that lacks the hits of a shard that failed or ran
     * out of time is an error, because the number computed from it would be too low without saying so
     */
    public static SearchResponse whole(SearchResponse response) {
        BudgetScope scope = BudgetScope.current();
        if (scope != null && scope.isAggregate() && (response.getFailedShards() > 0 || response.isTimedOut())) {
            String why = "a search of the aggregate is incomplete (" + response.getFailedShards() + " of "
                    + response.getTotalShards() + " shards failed" + (response.isTimedOut() ? ", timed out" : "")
                    + "), so its numbers would be wrong: run the query again";
            throw new FuseError.FuseErrorException(why, new FuseError("Incomplete search", why));
        }
        return response;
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
