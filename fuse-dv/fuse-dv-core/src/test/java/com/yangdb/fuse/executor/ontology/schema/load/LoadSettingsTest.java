package com.yangdb.fuse.executor.ontology.schema.load;

import com.typesafe.config.ConfigFactory;
import org.junit.Assert;
import org.junit.Test;

public class LoadSettingsTest {

    @Test
    public void testDefaultsWhenNothingIsConfigured() {
        LoadSettings settings = LoadSettings.fromConfig(ConfigFactory.empty());
        Assert.assertEquals(10_000, settings.maxRows());
        Assert.assertEquals(5L * 1024 * 1024, settings.maxBytes());
        Assert.assertEquals(5, settings.retries());
        Assert.assertEquals(200, settings.backoffMs());
        Assert.assertTrue(settings.profile());
        Assert.assertFalse(settings.forceMerge());
        Assert.assertEquals(1, settings.inFlight());
    }

    @Test
    public void testEveryKeyIsRead() {
        LoadSettings settings = LoadSettings.fromConfig(ConfigFactory.parseString(
                "load.bulk.maxRows=500\nload.bulk.maxMb=2\nload.bulk.retries=1\nload.bulk.backoffMs=50\nload.bulk.inFlight=4\n"
                        + "load.profile.enabled=false\nload.profile.forceMerge=true"));
        Assert.assertEquals(500, settings.maxRows());
        Assert.assertEquals(2L * 1024 * 1024, settings.maxBytes());
        Assert.assertEquals(1, settings.retries());
        Assert.assertEquals(50, settings.backoffMs());
        Assert.assertFalse(settings.profile());
        Assert.assertTrue(settings.forceMerge());
        Assert.assertEquals(4, settings.inFlight());
    }

    @Test
    public void testNonsenseValuesAreClamped() {
        LoadSettings settings = new LoadSettings(0, -5, -1, -1, true, false);
        Assert.assertEquals(1, settings.maxRows());
        Assert.assertEquals(1, settings.maxBytes());
        Assert.assertEquals(0, settings.retries());
        Assert.assertEquals(0, settings.backoffMs());
    }

    @Test
    public void testBulksInFlightOutsideOneToEightAreRefused() {
        Assert.assertEquals(8, LoadSettings.fromConfig(ConfigFactory.parseString("load.bulk.inFlight=8")).inFlight());
        for (int refused : new int[]{0, -1, 9}) {
            try {
                LoadSettings.fromConfig(ConfigFactory.parseString("load.bulk.inFlight=" + refused));
                Assert.fail("accepted " + refused);
            } catch (IllegalArgumentException e) {
                Assert.assertEquals("load.bulk.inFlight must be from 1 to 8, not " + refused, e.getMessage());
            }
        }
    }
}
