package com.yangdb.fuse.model.transport.cursor;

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

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * F25: ranks the nodes a {@code subgraph} cursor returns by spreading activation over the subgraph the query reached:
 * each start node (hop 0) scores 1, and crossing an edge outward multiplies by {@code decay} and the edge's weight
 * ({@code weightProperty}, else 1); a node's score sums every such path. {@code topK} keeps the best new nodes of each
 * page. Unset fields take their defaults.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SubgraphRank {
    public static final double DEFAULT_DECAY = 0.5;

    public SubgraphRank() {
    }

    public SubgraphRank(Double decay, String weightProperty, Integer topK) {
        this.decay = decay;
        this.weightProperty = weightProperty;
        this.topK = topK;
    }

    /** refuses a value the ranking can't use, naming the field */
    public void validate() {
        if (decay != null && (decay.isNaN() || decay <= 0 || decay > 1)) {
            throw new IllegalArgumentException("rank.decay is a number above 0 and at most 1, not " + decay);
        }
        if (weightProperty != null && weightProperty.trim().isEmpty()) {
            throw new IllegalArgumentException("rank.weightProperty is the name of an edge property, not empty");
        }
        if (topK != null && topK < 1) {
            throw new IllegalArgumentException("rank.topK is at least 1, not " + topK);
        }
    }

    /** the decay a ranking runs with: the request's, else {@link #DEFAULT_DECAY} */
    public double effectiveDecay() {
        return decay == null ? DEFAULT_DECAY : decay;
    }

    public Double getDecay() {
        return decay;
    }

    public void setDecay(Double decay) {
        this.decay = decay;
    }

    public String getWeightProperty() {
        return weightProperty;
    }

    public void setWeightProperty(String weightProperty) {
        this.weightProperty = weightProperty;
    }

    public Integer getTopK() {
        return topK;
    }

    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    @Override
    public String toString() {
        return "SubgraphRank{decay=" + decay + ", weightProperty=" + weightProperty + ", topK=" + topK + '}';
    }

    private Double decay;
    private String weightProperty;
    private Integer topK;
}
