package com.yangdb.fuse.epb.plan.estimation;

/*-
 * #%L
 * fuse-dv-epb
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

import com.typesafe.config.Config;
import com.yangdb.fuse.core.driver.TraversalBudgetSettings;

/**
 * Created by moti on 6/1/2017.
 */
public final class CostEstimationConfig {
    private double alpha;
    private double delta;
    private Long maxNodes;

    /** {@code epb.cost.alpha}, {@code epb.cost.delta} and the engine's {@code maxNodes} traversal budget (F26), if set */
    public static CostEstimationConfig fromConfig(Config conf) {
        return new CostEstimationConfig(conf.getDouble("epb.cost.alpha"), conf.getDouble("epb.cost.delta"),
                TraversalBudgetSettings.fromConfig(conf).getCaps().getMaxNodes());
    }

    public CostEstimationConfig(double alpha,double delta) {
        this(alpha, delta, null);
    }

    public CostEstimationConfig(double alpha, double delta, Long maxNodes) {
        this.alpha = alpha;
        this.delta = delta;
        this.maxNodes = maxNodes;
    }

    public double getAlpha() {
        return alpha;
    }

    public double getDelta() {
        return delta;
    }

    /** the cap of a variable-length estimate (F2.2): the engine's {@code maxNodes} budget; null when none is set */
    public Long getMaxNodes() {
        return maxNodes;
    }
}
