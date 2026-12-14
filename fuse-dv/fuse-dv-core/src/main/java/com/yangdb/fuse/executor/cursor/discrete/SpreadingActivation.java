package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * F25: spreading activation over a subgraph whose nodes have hops (pattern distance from the start). Each start node
 * (hop 0) scores 1; activation flows along each edge from the end with the smaller hop to the end with the larger one,
 * multiplied by the decay and the edge's weight; a node's score is the sum over every such path. Since hops strictly
 * grow along the flow, there is no cycle: one pass in hop order computes it exactly.
 */
final class SpreadingActivation {
    /** an edge between two nodes (keys), with its weight; an end may be unknown (null) */
    static final class Link {
        Link(String end1, String end2, double weight) {
            this.end1 = end1;
            this.end2 = end2;
            this.weight = weight;
        }

        final String end1;
        final String end2;
        final double weight;
    }

    private SpreadingActivation() {
    }

    /** the score of every node in {@code hops} (node key → hop) */
    static Map<String, Double> scores(Map<String, Integer> hops, Collection<Link> links, double decay) {
        Map<String, List<Link>> outward = new HashMap<>();
        for (Link link : links) {
            Integer hop1 = link.end1 == null ? null : hops.get(link.end1);
            Integer hop2 = link.end2 == null ? null : hops.get(link.end2);
            if (hop1 == null || hop2 == null || hop1.equals(hop2) || link.weight <= 0) {
                continue;
            }
            String from = hop1 < hop2 ? link.end1 : link.end2;
            outward.computeIfAbsent(from, k -> new ArrayList<>()).add(link);
        }
        Map<String, Double> scores = new HashMap<>();
        List<String> order = new ArrayList<>(hops.keySet());
        order.sort(Comparator.comparing(hops::get));
        for (String node : order) {
            scores.put(node, hops.get(node) == 0 ? 1.0 : 0.0);
        }
        for (String node : order) {
            double score = scores.get(node);
            if (score == 0) {
                continue;
            }
            for (Link link : outward.getOrDefault(node, Collections.emptyList())) {
                String to = node.equals(link.end1) ? link.end2 : link.end1;
                scores.merge(to, score * decay * link.weight, Double::sum);
            }
        }
        return scores;
    }

    /**
     * an edge's weight from its property value: a number, or a string that reads as one; anything else (or no value)
     * weighs 1, and a negative weight 0
     */
    static double weight(Object value) {
        double weight = 1.0;
        if (value instanceof Number) {
            weight = ((Number) value).doubleValue();
        } else if (value instanceof String) {
            try {
                weight = Double.parseDouble(((String) value).trim());
            } catch (NumberFormatException e) {
                weight = 1.0;
            }
        }
        if (Double.isNaN(weight) || Double.isInfinite(weight)) {
            return 1.0;
        }
        return Math.max(0.0, weight);
    }
}
