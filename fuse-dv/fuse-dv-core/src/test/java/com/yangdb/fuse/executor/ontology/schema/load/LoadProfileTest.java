package com.yangdb.fuse.executor.ontology.schema.load;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 7.16: the bulk-load profile, against an in-memory cluster */
public class LoadProfileTest {

    /** an in-memory stand-in for the cluster's index settings and mapping _meta */
    static class FakeOps implements LoadProfile.IndexOps {
        final Map<String, String> refresh = new HashMap<>();
        final Map<String, Integer> replicas = new HashMap<>();
        final Map<String, LoadProfile.Original> markers = new HashMap<>();
        final List<String> calls = new ArrayList<>();
        boolean failRestore;

        FakeOps index(String name, String refreshInterval, int replicaCount) {
            if (refreshInterval != null)
                refresh.put(name, refreshInterval);
            replicas.put(name, replicaCount);
            return this;
        }

        @Override
        public Optional<LoadProfile.Original> read(String index) {
            if (!replicas.containsKey(index))
                return Optional.empty();
            return Optional.of(new LoadProfile.Original(refresh.get(index), replicas.get(index)));
        }

        @Override
        public void apply(String index, LoadProfile.Original original) {
            markers.put(index, original);
            refresh.put(index, "-1");
            if (original.replicas > 0)
                replicas.put(index, 0);
            calls.add("apply " + index);
        }

        @Override
        public Optional<LoadProfile.Original> marker(String index) {
            return Optional.ofNullable(markers.get(index));
        }

        @Override
        public void restore(String index, LoadProfile.Original original) {
            if (failRestore)
                throw new IllegalStateException("cluster gone");
            if (original.refreshInterval == null)
                refresh.remove(index);
            else
                refresh.put(index, original.refreshInterval);
            replicas.put(index, original.replicas);
            markers.remove(index);
            calls.add("restore " + index);
        }

        @Override
        public void refresh(Collection<String> indices) {
            calls.add("refresh " + indices);
        }

        @Override
        public void forceMerge(Collection<String> indices) {
            calls.add("forcemerge " + indices);
        }
    }

    private static LoadSettings on() {
        return new LoadSettings(10, 1000, 1, 1, true, false);
    }

    private static List<String> indices(String... names) {
        return new ArrayList<>(new LinkedHashSet<>(Arrays.asList(names)));
    }

    @Test
    public void testSettingsAreOffDuringTheLoadAndRestoredAfter() {
        FakeOps ops = new FakeOps().index("a", null, 1).index("b", "5s", 2);
        List<String> during = new ArrayList<>();
        new LoadProfile(ops, on()).around(indices("a", "b"), () -> {
            during.add(ops.refresh.get("a") + "/" + ops.replicas.get("a"));
            during.add(ops.refresh.get("b") + "/" + ops.replicas.get("b"));
        });
        Assert.assertEquals(Arrays.asList("-1/0", "-1/0"), during);
        Assert.assertFalse("default refresh interval is restored as unset", ops.refresh.containsKey("a"));
        Assert.assertEquals(Integer.valueOf(1), ops.replicas.get("a"));
        Assert.assertEquals("5s", ops.refresh.get("b"));
        Assert.assertEquals(Integer.valueOf(2), ops.replicas.get("b"));
        Assert.assertTrue("the marker is cleared", ops.markers.isEmpty());
    }

    @Test
    public void testSessionAppliesEachIndexOnceWhenFirstSeenAndRestoresAllAtClose() {
        FakeOps ops = new FakeOps().index("a", null, 1).index("b", null, 1);
        LoadProfile.Session session = new LoadProfile(ops, on()).open();
        session.enter("a");
        session.enter("a");
        Assert.assertEquals(Arrays.asList("apply a"), ops.calls);
        session.enter("b");
        session.close();
        Assert.assertEquals(Arrays.asList("apply a", "apply b", "restore a", "restore b", "refresh [a, b]"), ops.calls);
    }

    @Test
    public void testSessionThatSawNoIndexTouchesNothing() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        new LoadProfile(ops, on()).open().close();
        Assert.assertTrue(ops.calls.isEmpty());
    }

    @Test
    public void testReplicasStayZeroWhenTheyWereZero() {
        FakeOps ops = new FakeOps().index("a", null, 0);
        List<Integer> during = new ArrayList<>();
        new LoadProfile(ops, on()).around(indices("a"), () -> during.add(ops.replicas.get("a")));
        Assert.assertEquals(Arrays.asList(0), during);
        Assert.assertEquals(Integer.valueOf(0), ops.replicas.get("a"));
    }

    @Test
    public void testFailedLoadStillRestoresTheSettings() {
        FakeOps ops = new FakeOps().index("a", "30s", 1);
        try {
            new LoadProfile(ops, on()).around(indices("a"), () -> {
                throw new IllegalStateException("load failed");
            });
            Assert.fail("the load's exception must propagate");
        } catch (IllegalStateException expected) {
            Assert.assertEquals("load failed", expected.getMessage());
        }
        Assert.assertEquals("30s", ops.refresh.get("a"));
        Assert.assertEquals(Integer.valueOf(1), ops.replicas.get("a"));
        Assert.assertTrue(ops.markers.isEmpty());
    }

    @Test
    public void testOnlyTheLoadedIndicesAreRefreshedAfterTheRestore() {
        FakeOps ops = new FakeOps().index("a", null, 1).index("b", null, 1).index("unrelated", null, 1);
        new LoadProfile(ops, on()).around(indices("a", "b"), () -> { });
        Assert.assertEquals(Arrays.asList("apply a", "apply b", "restore a", "restore b", "refresh [a, b]"), ops.calls);
        Assert.assertEquals("an index outside the load is untouched", Integer.valueOf(1), ops.replicas.get("unrelated"));
    }

    @Test
    public void testForceMergeOnlyWhenAsked() {
        FakeOps off = new FakeOps().index("a", null, 1);
        new LoadProfile(off, on()).around(indices("a"), () -> { });
        Assert.assertFalse(off.calls.toString(), off.calls.stream().anyMatch(c -> c.startsWith("forcemerge")));

        FakeOps merge = new FakeOps().index("a", null, 1);
        new LoadProfile(merge, new LoadSettings(10, 1000, 1, 1, true, true)).around(indices("a"), () -> { });
        Assert.assertEquals("forcemerge [a]", merge.calls.get(merge.calls.size() - 1));
    }

    @Test
    public void testProfileOffLeavesTheSettingsAlone() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        List<String> during = new ArrayList<>();
        new LoadProfile(ops, new LoadSettings(10, 1000, 1, 1, false, false))
                .around(indices("a"), () -> during.add(String.valueOf(ops.refresh.get("a"))));
        Assert.assertEquals(Arrays.asList("null"), during);
        Assert.assertTrue(ops.calls.toString(), ops.calls.isEmpty());
    }

    @Test
    public void testNoIndicesJustRunsTheLoad() {
        FakeOps ops = new FakeOps();
        int[] ran = {0};
        new LoadProfile(ops, on()).around(indices(), () -> ran[0]++);
        Assert.assertEquals(1, ran[0]);
        Assert.assertTrue(ops.calls.isEmpty());
    }

    @Test
    public void testAMissingIndexIsSkippedAndTheLoadStillRuns() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        int[] ran = {0};
        new LoadProfile(ops, on()).around(indices("a", "missing"), () -> ran[0]++);
        Assert.assertEquals(1, ran[0]);
        Assert.assertEquals(Integer.valueOf(1), ops.replicas.get("a"));
    }

    @Test
    public void testAFailureToRestoreDoesNotHideTheLoad() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        ops.failRestore = true;
        int[] ran = {0};
        new LoadProfile(ops, on()).around(indices("a"), () -> ran[0]++);
        Assert.assertEquals(1, ran[0]);
        Assert.assertTrue("the marker stays, so the next start can recover the index", ops.markers.containsKey("a"));
    }

    @Test
    public void testOverlappingLoadsRestoreOnlyWhenTheLastEnds() {
        FakeOps ops = new FakeOps().index("shared", "7s", 1);
        LoadProfile profile = new LoadProfile(ops, on());
        List<String> afterInner = new ArrayList<>();
        profile.around(indices("shared"), () ->
                profile.around(indices("shared"), () -> { }));
        Assert.assertEquals("one apply, one restore", 1, ops.calls.stream().filter(c -> c.startsWith("apply")).count());
        Assert.assertEquals(1, ops.calls.stream().filter(c -> c.startsWith("restore")).count());
        Assert.assertEquals("7s", ops.refresh.get("shared"));
        // the inner load ended while the outer one was still loading: settings were still off then
        FakeOps ops2 = new FakeOps().index("shared", "7s", 1);
        LoadProfile profile2 = new LoadProfile(ops2, on());
        profile2.around(indices("shared"), () -> {
            profile2.around(indices("shared"), () -> { });
            afterInner.add(ops2.refresh.get("shared"));
        });
        Assert.assertEquals(Arrays.asList("-1"), afterInner);
        Assert.assertEquals("7s", ops2.refresh.get("shared"));
    }

    @Test
    public void testAnInterruptedLoadIsRecoveredAtStart() {
        FakeOps ops = new FakeOps().index("a", null, 1).index("b", null, 1);
        // a load applied the profile to a, then the service died
        ops.apply("a", new LoadProfile.Original("2s", 2));
        List<String> restored = LoadProfile.recover(ops, indices("a", "b", "gone"));
        Assert.assertEquals(Arrays.asList("a"), restored);
        Assert.assertEquals("2s", ops.refresh.get("a"));
        Assert.assertEquals(Integer.valueOf(2), ops.replicas.get("a"));
        Assert.assertTrue(ops.markers.isEmpty());
    }

    @Test
    public void testRecoveryNeverFailsTheStart() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        ops.apply("a", new LoadProfile.Original(null, 1));
        ops.failRestore = true;
        Assert.assertTrue(LoadProfile.recover(ops, indices("a")).isEmpty());
    }

    @Test
    public void testALoadAfterACrashKeepsTheOriginalValuesFromTheMarker() {
        FakeOps ops = new FakeOps().index("a", null, 1);
        ops.apply("a", new LoadProfile.Original("9s", 1)); // crash left refresh -1, replicas 0, marker 9s/1
        new LoadProfile(ops, on()).around(indices("a"), () -> { });
        Assert.assertEquals("9s", ops.refresh.get("a"));
        Assert.assertEquals(Integer.valueOf(1), ops.replicas.get("a"));
    }
}
