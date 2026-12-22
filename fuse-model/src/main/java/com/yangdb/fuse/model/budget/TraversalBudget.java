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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Objects;

/**
 * F26: the limits one cursor's traversal may use. The engine's configuration sets the caps
 * ({@code fuse.traversal.budget.*}); a cursor request ({@code createCursorRequest.budget}) can lower them, never raise
 * them. A limit left out (null) is not checked.
 * <ul>
 *     <li>{@code maxNodes}: nodes the traversal reaches over the cursor: the starting nodes plus the far end of every
 *     relationship it follows (a node reached twice counts twice)</li>
 *     <li>{@code maxFrontier}: nodes one hop expands, over the cursor</li>
 *     <li>{@code maxEdgesPerNode}: relationships one hop follows from a single node</li>
 *     <li>{@code maxPaths}: partial paths a variable-length relationship ({@code [:T*n..m]}, F2.2) holds at one level,
 *     over the cursor</li>
 *     <li>{@code timeoutMs}: time one page call may spend in the traversal</li>
 *     <li>{@code onBreach}: {@code fail} (the default) refuses the call with an error naming the budget and the hop;
 *     {@code truncate} stops the traversal and returns what it found, flagged {@code truncated}</li>
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TraversalBudget {
    public static final String MAX_NODES = "maxNodes";
    public static final String MAX_FRONTIER = "maxFrontier";
    public static final String MAX_EDGES_PER_NODE = "maxEdgesPerNode";
    public static final String MAX_PATHS = "maxPaths";
    public static final String TIMEOUT_MS = "timeoutMs";

    public enum OnBreach {
        fail, truncate
    }

    public TraversalBudget() {
    }

    public TraversalBudget(Long maxNodes, Long maxFrontier, Long maxEdgesPerNode, Long timeoutMs, OnBreach onBreach) {
        this.maxNodes = maxNodes;
        this.maxFrontier = maxFrontier;
        this.maxEdgesPerNode = maxEdgesPerNode;
        this.timeoutMs = timeoutMs;
        this.onBreach = onBreach;
    }

    /** F2.2: the same budget with a {@code maxPaths} limit */
    public TraversalBudget withMaxPaths(Long maxPaths) {
        this.maxPaths = maxPaths;
        return this;
    }

    /**
     * the budget a cursor runs with: each limit is the lower of the configured cap and the requested one (a request
     * can't raise a cap); {@code onBreach} is the request's, else the configured one, else {@code fail}
     */
    public static TraversalBudget effective(TraversalBudget configured, TraversalBudget requested) {
        TraversalBudget caps = configured == null ? new TraversalBudget() : configured;
        TraversalBudget asked = requested == null ? new TraversalBudget() : requested;
        OnBreach onBreach = asked.onBreach != null ? asked.onBreach
                : caps.onBreach != null ? caps.onBreach : OnBreach.fail;
        return new TraversalBudget(
                lower(caps.maxNodes, asked.maxNodes),
                lower(caps.maxFrontier, asked.maxFrontier),
                lower(caps.maxEdgesPerNode, asked.maxEdgesPerNode),
                lower(caps.timeoutMs, asked.timeoutMs),
                onBreach).withMaxPaths(lower(caps.maxPaths, asked.maxPaths));
    }

    private static Long lower(Long cap, Long asked) {
        if (asked != null && asked < 0) {
            throw new IllegalArgumentException("a traversal budget is a positive number, not " + asked);
        }
        if (cap == null) {
            return asked;
        }
        return asked == null ? cap : Math.min(cap, asked);
    }

    /** whether any limit is set: without one the traversal runs unchecked */
    @JsonIgnore
    public boolean isLimited() {
        return maxNodes != null || maxFrontier != null || maxEdgesPerNode != null || maxPaths != null
                || timeoutMs != null;
    }

    public Long getMaxNodes() {
        return maxNodes;
    }

    public void setMaxNodes(Long maxNodes) {
        this.maxNodes = maxNodes;
    }

    public Long getMaxFrontier() {
        return maxFrontier;
    }

    public void setMaxFrontier(Long maxFrontier) {
        this.maxFrontier = maxFrontier;
    }

    public Long getMaxEdgesPerNode() {
        return maxEdgesPerNode;
    }

    public void setMaxEdgesPerNode(Long maxEdgesPerNode) {
        this.maxEdgesPerNode = maxEdgesPerNode;
    }

    public Long getMaxPaths() {
        return maxPaths;
    }

    public void setMaxPaths(Long maxPaths) {
        this.maxPaths = maxPaths;
    }

    public Long getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(Long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public OnBreach getOnBreach() {
        return onBreach;
    }

    public void setOnBreach(OnBreach onBreach) {
        this.onBreach = onBreach;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TraversalBudget)) return false;
        TraversalBudget that = (TraversalBudget) o;
        return Objects.equals(maxNodes, that.maxNodes) && Objects.equals(maxFrontier, that.maxFrontier)
                && Objects.equals(maxEdgesPerNode, that.maxEdgesPerNode) && Objects.equals(maxPaths, that.maxPaths)
                && Objects.equals(timeoutMs, that.timeoutMs)
                && onBreach == that.onBreach;
    }

    @Override
    public int hashCode() {
        return Objects.hash(maxNodes, maxFrontier, maxEdgesPerNode, maxPaths, timeoutMs, onBreach);
    }

    @Override
    public String toString() {
        return "TraversalBudget{maxNodes=" + maxNodes + ", maxFrontier=" + maxFrontier + ", maxEdgesPerNode="
                + maxEdgesPerNode + ", maxPaths=" + maxPaths + ", timeoutMs=" + timeoutMs + ", onBreach=" + onBreach + '}';
    }

    private Long maxNodes;
    private Long maxFrontier;
    private Long maxEdgesPerNode;
    private Long maxPaths;
    private Long timeoutMs;
    private OnBreach onBreach;
}
