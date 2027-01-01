package com.yangdb.fuse.dispatcher.provision;

import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class PointInTimesTest {

    @Test
    public void aCursorsPointInTimeIsReleasedOnceAndForgotten() {
        AtomicInteger deletes = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qA", "1");
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 1000, () -> { }, deletes::incrementAndGet));
        Assert.assertEquals("p", PointInTimes.get(cursor).get().getId());
        PointInTimes.release(cursor);
        PointInTimes.release(cursor);
        Assert.assertEquals(1, deletes.get());
        Assert.assertFalse(PointInTimes.get(cursor).isPresent());
    }

    @Test
    public void deletingAQueryReleasesTheTimesOfAllItsCursorsAndNoOthers() {
        AtomicInteger deletes = new AtomicInteger();
        PointInTimes.register(PointInTimes.cursorContext("qB", "1"), new PointInTimes.Handle("p1", 1000, () -> { }, deletes::incrementAndGet));
        PointInTimes.register(PointInTimes.cursorContext("qB", "2"), new PointInTimes.Handle("p2", 1000, () -> { }, deletes::incrementAndGet));
        PointInTimes.register(PointInTimes.cursorContext("qBB", "1"), new PointInTimes.Handle("p3", 1000, () -> { }, () -> { }));
        PointInTimes.releaseQuery("qB");
        Assert.assertEquals(2, deletes.get());
        Assert.assertTrue(PointInTimes.get(PointInTimes.cursorContext("qBB", "1")).isPresent());
        PointInTimes.releaseQuery("qBB");
    }

    @Test
    public void noContextMeansNoPointInTime() {
        Assert.assertFalse(PointInTimes.get(null).isPresent());
        Assert.assertFalse(PointInTimes.get("not-registered").isPresent());
    }

    @Test
    public void testForgottenPointInTimeIsLeftOpenForTheEngineThatReadsOn() {
        AtomicInteger deletes = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qF", "1");
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 1000, () -> { }, deletes::incrementAndGet));
        PointInTimes.forget(cursor);
        PointInTimes.release(cursor);
        Assert.assertEquals(0, deletes.get());
        Assert.assertFalse(PointInTimes.get(cursor).isPresent());
    }

    @Test
    public void testPointInTimeIsExtendedAfterAThirdOfItsKeepAliveWhileItIsRegistered() throws Exception {
        AtomicInteger extensions = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qE", "1");
        PointInTimes.extend(cursor);
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 600, extensions::incrementAndGet, () -> { }));
        Thread.sleep(210);
        PointInTimes.extend(cursor);
        Assert.assertEquals(1, extensions.get());
        PointInTimes.release(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals("released", 1, extensions.get());
    }

    @Test
    public void testPointInTimeIsExtendedAsOftenAsTheLeaseOfItsQueryOrMore() {
        Assert.assertEquals(10_000, PointInTimes.millisBetweenExtensions(3_600_000));
        Assert.assertEquals(3_000, PointInTimes.millisBetweenExtensions(9_000));
    }

    @Test
    public void testPointInTimeIsNotExtendedOnEveryPage() {
        AtomicInteger extensions = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qE", "2");
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 3_600_000, extensions::incrementAndGet, () -> { }));
        PointInTimes.extend(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals(0, extensions.get());
        PointInTimes.release(cursor);
    }
}
