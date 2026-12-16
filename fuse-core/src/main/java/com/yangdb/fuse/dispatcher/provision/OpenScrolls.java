package com.yangdb.fuse.dispatcher.provision;

/*-
 * #%L
 * fuse-core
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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The OpenSearch scrolls each cursor has open (Q54).
 * <p>
 * Keyed by the cursor's traversal context, {@code <queryId>.<cursorId>}, like {@link PointInTimes}. A search registers
 * its scroll, with how to clear it, when OpenSearch opens it, and forgets it when it clears it at the end of its hits.
 * A search whose reader stops early (a page that is full, a traversal budget that stops a hop, an error) leaves its
 * scroll open on the cluster until its keep-alive ends; it is cleared here when its cursor or query is deleted or
 * expires. Each scroll holds one context per shard against {@code search.max_open_scroll_context} (500 per node by
 * default).
 * <p>
 * Before this, the cursor's {@code clearScrolls()} only removed metrics that were never registered in the shared
 * registry, so a deleted cursor cleared nothing on the cluster.
 */
public final class OpenScrolls {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenScrolls.class);
    private static final Map<String, Map<String, Runnable>> BY_CURSOR = new ConcurrentHashMap<>();

    private OpenScrolls() {
    }

    /** a scroll a search of this cursor opened, and how to clear it */
    public static void register(String cursorContext, String scrollId, Runnable clear) {
        if (cursorContext == null || scrollId == null) {
            return;
        }
        BY_CURSOR.computeIfAbsent(cursorContext, k -> new ConcurrentHashMap<>()).put(scrollId, clear);
    }

    /** the search cleared its scroll itself */
    public static void forget(String cursorContext, String scrollId) {
        if (cursorContext == null || scrollId == null) {
            return;
        }
        BY_CURSOR.computeIfPresent(cursorContext, (k, scrolls) -> {
            scrolls.remove(scrollId);
            return scrolls.isEmpty() ? null : scrolls;
        });
    }

    /** clears every scroll the cursor still has open; returns how many it cleared */
    public static int release(String cursorContext) {
        if (cursorContext == null) {
            return 0;
        }
        Map<String, Runnable> scrolls = BY_CURSOR.remove(cursorContext);
        if (scrolls == null) {
            return 0;
        }
        for (Map.Entry<String, Runnable> scroll : scrolls.entrySet()) {
            try {
                scroll.getValue().run();
            } catch (RuntimeException e) {
                // the cluster drops the scroll when its keep-alive ends
                LOGGER.warn("scroll {} of cursor {} not cleared: {}", scroll.getKey(), cursorContext, e.toString());
            }
        }
        return scrolls.size();
    }

    /** clears the scrolls of every cursor of a query (on delete or expiry) */
    public static void releaseQuery(String queryId) {
        String prefix = queryId + ".";
        List<String> cursors = new ArrayList<>();
        BY_CURSOR.keySet().stream().filter(k -> k.startsWith(prefix)).forEach(cursors::add);
        cursors.forEach(OpenScrolls::release);
    }

    /** how many scrolls this cursor has open */
    public static int count(String cursorContext) {
        Map<String, Runnable> scrolls = cursorContext == null ? null : BY_CURSOR.get(cursorContext);
        return scrolls == null ? 0 : scrolls.size();
    }

    /** how many scrolls are open over all cursors (tests, diagnostics) */
    public static int size() {
        return BY_CURSOR.values().stream().mapToInt(Map::size).sum();
    }
}
