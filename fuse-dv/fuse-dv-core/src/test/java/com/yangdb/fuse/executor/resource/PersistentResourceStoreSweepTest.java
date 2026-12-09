package com.yangdb.fuse.executor.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;

/**
 * The periodic expiry sweep of F35.4: on by default, off at 0, and a failed sweep does not escape. The deletes
 * themselves are tested in {@code PersistentResourceStoreIT}.
 */
public class PersistentResourceStoreSweepTest {
    private final PersistentResourceStore store = new PersistentResourceStore(() -> null, new ObjectMapper(), Collections.emptySet());

    @After
    public void stopSweep() {
        store.stopSweep();
    }

    @Test
    public void testDefaultIsHourly() {
        Assert.assertEquals(60, PersistentResourceStore.DEFAULT_SWEEP_MINUTES);
        Assert.assertEquals("fuse.resources.sweepMinutes", PersistentResourceStore.sweepMinutesName);
        store.setSweepMinutes(null);
        Assert.assertTrue(store.isSweeping());
    }

    @Test
    public void testZeroSwitchesTheSweepOff() {
        store.setSweepMinutes(5);
        Assert.assertTrue(store.isSweeping());
        store.setSweepMinutes(0);
        Assert.assertFalse(store.isSweeping());
        store.setSweepMinutes(-1);
        Assert.assertFalse(store.isSweeping());
    }

    @Test
    public void testAFailedSweepIsLoggedNotThrown() {
        //the store has no client, so the delete throws
        store.sweepQuietly();
    }
}
