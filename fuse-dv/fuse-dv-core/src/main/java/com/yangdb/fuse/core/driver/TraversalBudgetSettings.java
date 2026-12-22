package com.yangdb.fuse.core.driver;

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

import com.typesafe.config.Config;
import com.yangdb.fuse.model.budget.TraversalBudget;

/**
 * F26: the engine's traversal budget caps, from {@code fuse.traversal.budget.*}: {@code maxNodes}, {@code maxFrontier},
 * {@code maxEdgesPerNode}, {@code timeoutMs} (each optional: unset is unlimited), {@code maxPaths} (F2.2: unset is
 * {@link #DEFAULT_MAX_PATHS}) and {@code onBreach} ({@code fail}, the default, or {@code truncate}). Zero or less is no
 * cap. A cursor request's {@code budget} can lower each cap, never raise it.
 */
public class TraversalBudgetSettings {
    public static final String PREFIX = "fuse.traversal.budget.";
    /** F2.2: partial paths a variable-length relationship holds at one level. A starting value, not measured. */
    public static final long DEFAULT_MAX_PATHS = 100_000L;

    public static TraversalBudgetSettings fromConfig(Config conf) {
        return new TraversalBudgetSettings(new TraversalBudget(
                positive(conf, TraversalBudget.MAX_NODES),
                positive(conf, TraversalBudget.MAX_FRONTIER),
                positive(conf, TraversalBudget.MAX_EDGES_PER_NODE),
                positive(conf, TraversalBudget.TIMEOUT_MS),
                conf.hasPath(PREFIX + "onBreach")
                        ? TraversalBudget.OnBreach.valueOf(conf.getString(PREFIX + "onBreach")) : null)
                .withMaxPaths(conf.hasPath(PREFIX + TraversalBudget.MAX_PATHS)
                        ? positive(conf, TraversalBudget.MAX_PATHS) : Long.valueOf(DEFAULT_MAX_PATHS)));
    }

    /** a cap; zero or less means no cap */
    private static Long positive(Config conf, String key) {
        if (!conf.hasPath(PREFIX + key)) {
            return null;
        }
        long value = conf.getLong(PREFIX + key);
        return value > 0 ? value : null;
    }

    public TraversalBudgetSettings(TraversalBudget caps) {
        this.caps = caps == null ? new TraversalBudget() : caps;
    }

    /** no caps: only a cursor request's own budget applies */
    public static TraversalBudgetSettings none() {
        return new TraversalBudgetSettings(null);
    }

    public TraversalBudget getCaps() {
        return caps;
    }

    /** the budget a cursor runs with: the caps, lowered by the request's own */
    public TraversalBudget effective(TraversalBudget requested) {
        return TraversalBudget.effective(caps, requested);
    }

    private final TraversalBudget caps;
}
