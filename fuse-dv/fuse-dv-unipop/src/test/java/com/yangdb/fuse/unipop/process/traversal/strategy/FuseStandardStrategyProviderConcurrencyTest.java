package com.yangdb.fuse.unipop.process.traversal.strategy;

import org.apache.tinkerpop.gremlin.process.traversal.TraversalStrategies;
import org.apache.tinkerpop.gremlin.process.traversal.TraversalStrategy;
import org.apache.tinkerpop.gremlin.process.traversal.strategy.optimization.PathRetractionStrategy;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * KNOWN_ISSUES Q50: the global strategies are computed on the provider's first use, shared by every graph after it.
 * They used to be published in two steps without a lock: first the whole global list, then the same list without
 * {@link PathRetractionStrategy}. A request racing the first one could read the first, unfiltered, list and run its
 * traversal with {@code PathRetractionStrategy}. Each round resets the cache and starts many first uses at once.
 */
public class FuseStandardStrategyProviderConcurrencyTest {
    private static final int THREADS = 16;
    private static final int ROUNDS = 300;

    @After
    public void tearDown() throws Exception {
        reset();
    }

    /** the cache back to "never used" (the field is private: read by reflection, so the test also ran before the fix) */
    private static void reset() throws Exception {
        Field field = FuseStandardStrategyProvider.class.getDeclaredField("globalTraversalStrategies");
        field.setAccessible(true);
        field.set(null, null);
    }

    private static boolean hasPathRetraction(TraversalStrategies strategies) {
        for (TraversalStrategy<?> strategy : strategies.toList()) {
            if (strategy instanceof PathRetractionStrategy)
                return true;
        }
        return false;
    }

    @Test
    public void testConcurrentFirstUsesNeverSeeTheUnfilteredGlobalStrategies() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        int leaked = 0;
        int calls = 0;
        try {
            for (int round = 0; round < ROUNDS; round++) {
                reset();
                CyclicBarrier start = new CyclicBarrier(THREADS);
                List<Future<TraversalStrategies>> results = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    results.add(pool.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        return new FuseStandardStrategyProvider().get();
                    }));
                }
                for (Future<TraversalStrategies> result : results) {
                    calls++;
                    if (hasPathRetraction(result.get(30, TimeUnit.SECONDS)))
                        leaked++;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        Assert.assertEquals("calls that got PathRetractionStrategy, of " + calls, 0, leaked);
    }

    @Test
    public void testEveryUseGetsTheSameGlobalStrategiesWithoutPathRetraction() throws Exception {
        reset();
        TraversalStrategies first = new FuseStandardStrategyProvider().get();
        TraversalStrategies second = new FuseStandardStrategyProvider().get();
        Assert.assertFalse(hasPathRetraction(first));
        Assert.assertEquals(first.toList().size(), second.toList().size());
        Assert.assertTrue("the provider adds the global strategies to its own", first.toList().size() > 1);
    }
}
