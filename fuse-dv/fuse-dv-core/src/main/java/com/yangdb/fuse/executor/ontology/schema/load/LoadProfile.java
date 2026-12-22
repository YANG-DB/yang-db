package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bulk-load profile (OpenSearch review 7.16): while a graph is loaded, {@code index.refresh_interval} is -1 and
 * {@code index.number_of_replicas} is 0 (only when it is above 0). Both are restored in a {@code finally}, then only the
 * loaded indices are refreshed (optionally force merged). The original values are kept in a document of the
 * {@code .yangdb_load_profile} index while the profile is on, so {@link #recover} can restore an index after a crash in the middle of a load.
 * Concurrent loads of the same index share one profile: the first applies it, the last restores it.
 */
public class LoadProfile {
    private static final Logger logger = LoggerFactory.getLogger(LoadProfile.class);

    /** the settings an index had before the profile */
    public static class Original {
        /** null when the index did not set it (the default applies) */
        public final String refreshInterval;
        public final int replicas;

        public Original(String refreshInterval, int replicas) {
            this.refreshInterval = refreshInterval;
            this.replicas = replicas;
        }
    }

    /** what the profile needs from the cluster: a client in service, an in-memory fake in unit tests */
    public interface IndexOps {
        /** the current settings, empty when the index doesn't exist */
        Optional<Original> read(String index);

        /** writes the marker and sets refresh_interval -1 (and replicas 0 when above 0) */
        void apply(String index, Original original);

        /** the marker left by {@link #apply}, if any */
        Optional<Original> marker(String index);

        /** puts the original values back and clears the marker */
        void restore(String index, Original original);

        void refresh(Collection<String> indices);

        void forceMerge(Collection<String> indices);
    }

    /** per index: the loads in the profile now, and the settings to restore when the last one ends */
    private static final class Active {
        int loads = 1;
        final Original original;

        Active(Original original) {
            this.original = original;
        }
    }

    private static final Map<String, Active> active = new ConcurrentHashMap<>();

    private final IndexOps ops;
    private final LoadSettings settings;

    public LoadProfile(IndexOps ops, LoadSettings settings) {
        this.ops = ops;
        this.settings = settings;
    }

    /**
     * runs {@code load} inside the profile. The load's own exception propagates after the settings are restored.
     */
    public void around(Collection<String> indices, Runnable load) {
        Session session = open();
        try {
            indices.forEach(session::enter);
            load.run();
        } finally {
            session.close();
        }
    }

    /** a load whose indices are known only as its rows arrive: {@link Session#enter} each before sending to it */
    public Session open() {
        return new Session();
    }

    /** the indices one load put in the profile; {@link #close} restores and refreshes them */
    public final class Session {
        private final Set<String> indices = new LinkedHashSet<>();
        private final List<String> applied = new ArrayList<>();

        /** puts {@code index} in the profile the first time this load sees it */
        public void enter(String index) {
            if (!settings.profile() || !indices.add(index))
                return;
            try {
                LoadProfile.this.enter(index, applied);
            } catch (RuntimeException e) {
                logger.warn("load profile not applied to {}: {}", index, e.toString());
            }
        }

        public void close() {
            if (!indices.isEmpty())
                leave(indices, applied);
        }
    }

    private void enter(String index, List<String> applied) {
        synchronized (active) {
            Active running = active.get(index);
            if (running != null) {
                running.loads++;
                applied.add(index);
                return;
            }
            Optional<Original> original = ops.read(index);
            if (!original.isPresent())
                return;
            //an index still marked by an interrupted load keeps the values the marker holds
            Original base = ops.marker(index).orElse(original.get());
            ops.apply(index, base);
            active.put(index, new Active(base));
            applied.add(index);
        }
    }

    private void leave(Collection<String> indices, List<String> applied) {
        for (String index : applied) {
            synchronized (active) {
                Active running = active.get(index);
                if (--running.loads > 0)
                    continue;
                active.remove(index);
                try {
                    ops.restore(index, running.original);
                } catch (RuntimeException e) {
                    logger.error("could not restore the settings of {}: {}", index, e.toString());
                }
            }
        }
        List<String> loaded = new ArrayList<>(indices);
        try {
            ops.refresh(loaded);
            if (settings.forceMerge())
                ops.forceMerge(loaded);
        } catch (RuntimeException e) {
            logger.error("refresh of the loaded indices failed: {}", e.toString());
        }
    }

    /**
     * service start: restores every index a load left in the profile (a crash or a kill between apply and restore).
     *
     * @return the indices restored
     */
    public static List<String> recover(IndexOps ops, Iterable<String> indices) {
        List<String> restored = new ArrayList<>();
        for (String index : indices) {
            try {
                Optional<Original> marker = ops.marker(index);
                if (marker.isPresent()) {
                    ops.restore(index, marker.get());
                    restored.add(index);
                    logger.warn("restored the settings of {} after an interrupted load", index);
                }
            } catch (RuntimeException e) {
                logger.error("could not recover the settings of {}: {}", index, e.toString());
            }
        }
        return restored;
    }
}
