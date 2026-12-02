package com.yangdb.fuse.executor.projection;

import org.junit.Assert;
import org.junit.Test;

import java.time.Duration;

/** F22.3: the durations DELETE /fuse/projection?olderThan= takes. */
public class SavedResultsStoreTest {
    @Test
    public void durations() {
        Assert.assertEquals(Duration.ofDays(7), SavedResultsStore.duration("7d"));
        Assert.assertEquals(Duration.ofHours(12), SavedResultsStore.duration("12h"));
        Assert.assertEquals(Duration.ofMinutes(30), SavedResultsStore.duration(" 30M "));
        Assert.assertEquals(Duration.ofSeconds(45), SavedResultsStore.duration("45s"));
        Assert.assertEquals(Duration.ofMillis(500), SavedResultsStore.duration("500ms"));
        Assert.assertEquals(Duration.ofDays(14), SavedResultsStore.duration("2w"));
    }

    @Test
    public void anOlderThanThatIsNoDurationIsRefused() {
        for (String bad : new String[]{null, "", "7", "d", "-1d", "7 days", "all"}) {
            try {
                SavedResultsStore.duration(bad);
                Assert.fail("accepted '" + bad + "'");
            } catch (IllegalArgumentException expected) {
                // a 400, and nothing deleted
            }
        }
    }
}
