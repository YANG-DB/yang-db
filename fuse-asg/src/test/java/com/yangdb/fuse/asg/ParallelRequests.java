package com.yangdb.fuse.asg;

/*-
 * #%L
 * fuse-asg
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

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import org.junit.Assert;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Sends requests to one engine from several threads and compares every answer with the one the same request gets alone:
 * state shared by requests can also change an answer without an error (KNOWN_ISSUES Q82, Q107).
 * {@code -Drequests.race.rounds=1000} repeats a test longer.
 */
public class ParallelRequests {
    private static final int ROUNDS = Integer.getInteger("requests.race.rounds", 100);
    private static final int THREADS = 8;
    private static final int REQUESTS = 25;

    /** the query's tree, and whether each group of conditions is an AND (all) or an OR (some), which the tree doesn't show */
    public static String describe(AsgQuery query) {
        return AsgQueryDescriptor.print(query)
                + "\ngroups " + AsgQueryUtil.elements(query, EPropGroup.class).stream()
                .map(group -> group.geteNum() + ":" + group.geteBase().getQuantType()).collect(Collectors.toList())
                + AsgQueryUtil.elements(query, RelPropGroup.class).stream()
                .map(group -> group.geteNum() + ":" + group.geteBase().getQuantType()).collect(Collectors.toList());
    }

    /**
     * @param engine what the requests share, made anew for every round
     * @param answer one request to an engine, and its answer as text
     */
    public static <E, R> void assertAnsweredAsAlone(Supplier<E> engine, List<R> requests, BiFunction<E, R, String> answer) throws Exception {
        Map<R, String> alone = new LinkedHashMap<>();
        E single = engine.get();
        for (R request : requests)
            alone.put(request, answer.apply(single, request));
        Assert.assertEquals("each request has an answer of its own", requests.size(), alone.values().stream().distinct().count());

        AtomicInteger changed = new AtomicInteger();
        Map<String, AtomicInteger> errors = new ConcurrentHashMap<>();
        Map<R, String> examples = new ConcurrentHashMap<>();
        ExecutorService threads = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                E shared = engine.get();
                CyclicBarrier start = new CyclicBarrier(THREADS);
                List<Future<?>> running = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    int thread = t;
                    running.add(threads.submit(() -> {
                        start.await();
                        for (int i = 0; i < REQUESTS; i++) {
                            R request = requests.get((thread * 3 + i) % requests.size());
                            try {
                                String answered = answer.apply(shared, request);
                                if (!alone.get(request).equals(answered)) {
                                    changed.incrementAndGet();
                                    examples.putIfAbsent(request, answered);
                                }
                            } catch (RuntimeException e) {
                                Throwable cause = e.getCause() == null ? e : e.getCause();
                                errors.computeIfAbsent(cause.getClass().getSimpleName(), name -> new AtomicInteger()).incrementAndGet();
                            }
                        }
                        return null;
                    }));
                }
                for (Future<?> future : running)
                    future.get();
            }
        } finally {
            threads.shutdownNow();
        }
        if (changed.get() > 0 || !errors.isEmpty()) {
            Assert.fail(String.format("of %d requests these threw: %s; %d got another answer:%n%s",
                    ROUNDS * THREADS * REQUESTS, new TreeMap<>(errors), changed.get(), examples.entrySet().stream()
                            .map(e -> e.getKey() + "\n-- alone\n" + alone.get(e.getKey()) + "\n-- in parallel\n" + e.getValue())
                            .collect(Collectors.joining("\n"))));
        }
    }
}
