package com.yangdb.fuse.model.budget;

/*-
 * #%L
 * fuse-model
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

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import static com.yangdb.fuse.model.budget.TraversalBudget.*;

/**
 * F26: the traversal budget of one cursor while it runs. The page driver keeps one per cursor and runs each page call
 * with {@link #run(Supplier)}, which binds it to the calling thread; the controllers that fetch a hop from OpenSearch
 * find it with {@link #current()} ({@code null} when no budget applies, and then they do nothing more) and count what
 * they read as they read it, on the lazy results: no extra request is made.
 * <p>
 * Node, frontier, per-node and per-level path counts add up over the cursor's pages (a hop's frontier also adds up
 * over the levels of a variable-length relationship: they are one hop); the time limit applies to each page call. The
 * nodes of a plain scan count per page instead (Q68, {@code nodesPerPage}). When a
 * limit is passed the cursor either fails ({@link BudgetExceededException}) or, with {@code onBreach: truncate}, stops:
 * every hop returns nothing more, now and in later pages, and {@link #getBreach()} says which budget ran out.
 */
public final class BudgetScope {
    private static final ThreadLocal<BudgetScope> CURRENT = new ThreadLocal<>();

    /** the budget of the page call running on this thread, or {@code null} */
    public static BudgetScope current() {
        return CURRENT.get();
    }

    public BudgetScope(TraversalBudget budget) {
        this(budget, false);
    }

    /** @param nodesPerPage Q68: count {@code maxNodes} per page, not over the cursor (a plain scan, which follows no hop) */
    public BudgetScope(TraversalBudget budget, boolean nodesPerPage) {
        this(budget, nodesPerPage, System::nanoTime);
    }

    BudgetScope(TraversalBudget budget, LongSupplier nanoClock) {
        this(budget, false, nanoClock);
    }

    private BudgetScope(TraversalBudget budget, boolean nodesPerPage, LongSupplier nanoClock) {
        this.budget = budget;
        this.nodesPerPage = nodesPerPage;
        this.nanoClock = nanoClock;
        this.frontierByHop = new HashMap<>();
        this.edgesByNode = new HashMap<>();
        this.pathsByLevel = new HashMap<>();
    }

    /**
     * F18: the cursor computes an aggregate, so a read that stops at an internal limit is flagged: its number would be
     * too low
     */
    public BudgetScope forAggregate() {
        this.aggregate = true;
        return this;
    }

    public boolean isAggregate() {
        return aggregate;
    }

    /** runs one page call under this budget: bound to this thread, its time counted from now */
    public <T> T run(Supplier<T> call) {
        BudgetScope outer = CURRENT.get();
        CURRENT.set(this);
        synchronized (this) {
            this.deadline = budget.getTimeoutMs() == null ? Long.MAX_VALUE
                    : nanoClock.getAsLong() + budget.getTimeoutMs() * 1_000_000L;
        }
        newPage();
        try {
            return call.get();
        } finally {
            if (outer == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(outer);
            }
        }
    }

    /**
     * Q68: the cursor starts another page: its nodes count from zero when they count per page. A cursor that reads
     * several pages in one page call (a projection) calls this between them. A scope that passed {@code maxNodes} stays
     * there: the node that passed it is read and lost, so reading on would skip a row in silence.
     */
    public synchronized void newPage() {
        if (nodesPerPage && (budget.getMaxNodes() == null || nodes <= budget.getMaxNodes())) {
            nodes = 0;
        }
    }

    /** Q68: {@code maxNodes} counts per page: the cursor reads a plain scan */
    public boolean isNodesPerPage() {
        return nodesPerPage;
    }

    public TraversalBudget getBudget() {
        return budget;
    }

    /** the budget that cut the traversal short ({@code onBreach: truncate}), or {@code null} */
    public synchronized BudgetBreach getBreach() {
        return breach;
    }

    /**
     * Q73: the engine's cap that lowered the query's own limit, or {@code null}. The traversal goes on and later pages
     * may hold rows, so it belongs on the cursor's last page: a client may stop at a page flagged {@code truncated}
     */
    public synchronized BudgetBreach getFlagged() {
        return flagged;
    }

    /** Q73: a search left rows out, whatever {@code onBreach} says; the traversal goes on, see {@link #getFlagged()} */
    public synchronized void flag(String which, long limit, String hop) {
        if (flagged == null) {
            flagged = new BudgetBreach(which, limit, hop);
        }
    }

    /**
     * a hop is about to expand {@code frontier} nodes: true when it may, false when the traversal is stopped
     * ({@code truncate}); throws when a limit is passed and the cursor fails
     */
    public synchronized boolean enter(String hop, int frontier) {
        if (breach != null || !inTime(hop)) {
            return false;
        }
        Long max = budget.getMaxFrontier();
        if (passes(frontierByHop, hop, frontier, max)) {
            return breached(MAX_FRONTIER, max, hop);
        }
        return true;
    }

    /**
     * F2.2: a variable-length relationship's hop holds one more partial path at {@code level} (1 is its first
     * relationship): true when it may keep it, false when the traversal is stopped ({@code truncate}); throws when
     * {@code maxPaths} is passed and the cursor fails
     */
    public synchronized boolean path(String hop, int level) {
        if (breach != null || !inTime(hop)) {
            return false;
        }
        Long max = budget.getMaxPaths();
        if (passes(pathsByLevel, hop + '\u0000' + level, 1, max)) {
            return breached(MAX_PATHS, max, hop);
        }
        return true;
    }

    /** the starting nodes a hop reads, each counted as a node reached */
    public <E> Iterator<E> nodes(String hop, Iterator<E> nodes) {
        return new Counted<>(hop, nodes, node -> admitNode(hop));
    }

    /**
     * the relationships a hop follows, each counted against the node it leaves ({@code from} gives that node's key:
     * type and id) and its far end counted as a node reached
     */
    public <E> Iterator<E> edges(String hop, Iterator<E> edges, Function<E, Object> from) {
        return new Counted<>(hop, edges, edge -> admitEdge(hop, from.apply(edge)));
    }

    private synchronized boolean admitNode(String hop) {
        Long max = budget.getMaxNodes();
        if (max != null && ++nodes > max) {
            return breached(MAX_NODES, max, hop);
        }
        return true;
    }

    private synchronized boolean admitEdge(String hop, Object from) {
        Long max = budget.getMaxEdgesPerNode();
        if (passes(edgesByNode, hop + '\u0000' + from, 1, max)) {
            return breached(MAX_EDGES_PER_NODE, max, hop);
        }
        return admitNode(hop);
    }

    /** adds {@code count} to the key's count: whether it now passes {@code max} (never, without a max) */
    private static boolean passes(Map<String, Long> counts, String key, long count, Long max) {
        return max != null && counts.merge(key, count, Long::sum) > max;
    }

    private synchronized boolean inTime(String hop) {
        if (deadline != Long.MAX_VALUE && nanoClock.getAsLong() > deadline) {
            return breached(TIMEOUT_MS, budget.getTimeoutMs(), hop);
        }
        return true;
    }

    private synchronized boolean stopped() {
        return breach != null;
    }

    /**
     * a limit was passed: fail, or stop the traversal and remember why (the first breach only); always false. Public for
     * a limit counted outside this scope (Q69: the engine's scan cap)
     */
    public synchronized boolean breached(String which, long limit, String hop) {
        BudgetBreach found = new BudgetBreach(which, limit, hop);
        if (budget.getOnBreach() != OnBreach.truncate) {
            throw new BudgetExceededException(found);
        }
        if (breach == null) {
            breach = found;
        }
        return false;
    }

    /** reads ahead one element so that the one passing a limit is never returned */
    private final class Counted<E> implements Iterator<E> {
        Counted(String hop, Iterator<E> inner, Function<E, Boolean> admit) {
            this.hop = hop;
            this.inner = inner;
            this.admit = admit;
        }

        @Override
        public boolean hasNext() {
            if (ready) {
                return true;
            }
            if (stopped() || !inTime(hop) || !inner.hasNext()) {
                return false;
            }
            E element = inner.next();
            if (!admit.apply(element)) {
                return false;
            }
            next = element;
            ready = true;
            return true;
        }

        @Override
        public E next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            ready = false;
            E element = next;
            next = null;
            return element;
        }

        private final String hop;
        private final Iterator<E> inner;
        private final Function<E, Boolean> admit;
        private E next;
        private boolean ready;
    }

    private final TraversalBudget budget;
    private final boolean nodesPerPage;
    private boolean aggregate;
    private final LongSupplier nanoClock;
    private final Map<String, Long> frontierByHop;
    private final Map<String, Long> edgesByNode;
    private final Map<String, Long> pathsByLevel;
    private long nodes;
    private long deadline = Long.MAX_VALUE;
    private BudgetBreach breach;
    private BudgetBreach flagged;
}
