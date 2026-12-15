package com.yangdb.fuse.dispatcher.provision;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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

import com.codahale.metrics.MetricFilter;
import com.codahale.metrics.MetricRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.Collections;

/**
 * scroll provisioning API for a traversal
 */
public interface ScrollProvisioning {

    String SCROLLS_REGISTRY = "Scrolls_Registry";

    boolean addScroll(String scrollId, long timeout);

    /** a scroll the search opened, with how to clear it on the cluster if the search is left before its end (Q54) */
    default boolean addScroll(String scrollId, long timeout, Runnable clear) {
        return addScroll(scrollId, timeout);
    }

    boolean clearScroll(String scrollId);

    Collection<String> getActiveScrolls();

    boolean clearScrolls();

    /** the Point in Time this traversal's searches read, when its cursor is consistent (ROADMAP 7.8) */
    default java.util.Optional<PointInTimes.Handle> pointInTime() {
        return java.util.Optional.empty();
    }

    class NoOpScrollProvisioning implements ScrollProvisioning {
        private Logger logger = LoggerFactory.getLogger(NoOpScrollProvisioning.class);

        public static NoOpScrollProvisioning INSTANCE = new NoOpScrollProvisioning();

        @Override
        public boolean addScroll(String scrollId, long timeout) {
            logger.info(String.format("Adding scroll %s", scrollId));
            return false;
        }

        @Override
        public boolean clearScroll(String scrollId) {
            logger.info(String.format("remove scroll %s", scrollId));
            return false;
        }

        @Override
        public Collection<String> getActiveScrolls() {
            return Collections.emptyList();
        }

        @Override
        public boolean clearScrolls() {
            return false;
        }
    }

    class MetricRegistryScrollProvisioning implements ScrollProvisioning {
        private String context;
        private MetricRegistry scrollRegistry;
        private MetricRegistry metricRegistry;

        @Override
        public java.util.Optional<PointInTimes.Handle> pointInTime() {
            return PointInTimes.get(this.context);
        }

        public MetricRegistryScrollProvisioning(MetricRegistry metricRegistry,String context) {
            this.metricRegistry = metricRegistry;
            this.context = context;
            try {
                String prefix = String.format("%s.%s", SCROLLS_REGISTRY, context);
                scrollRegistry = metricRegistry.register(prefix, new MetricRegistry());
            } catch (Throwable alreadyRegistered) {
                //ignored
            }
        }

        @Override
        public boolean addScroll(String scrollId, long timeout) {
            if (scrollRegistry.counter(scrollId).getCount() != 0)
                return true;

            scrollRegistry.counter(scrollId).inc(1);
            return true;
        }

        @Override
        public boolean addScroll(String scrollId, long timeout, Runnable clear) {
            OpenScrolls.register(this.context, scrollId, clear);
            return addScroll(scrollId, timeout);
        }

        @Override
        public boolean clearScroll(String scrollId) {
            OpenScrolls.forget(this.context, scrollId);
            scrollRegistry.remove(scrollId);
            return true;
        }

        @Override
        public Collection<String> getActiveScrolls() {
            return scrollRegistry.getMetrics().keySet();
        }

        @Override
        public boolean clearScrolls() {
            scrollRegistry.removeMatching(MetricFilter.ALL);
            String prefix = String.format("%s.%s", SCROLLS_REGISTRY, context);
            return metricRegistry.remove(prefix);
        }
    }
}
