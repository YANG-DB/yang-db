package com.yangdb.fuse.dispatcher.provision;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class PointInTimesTest {

    @Test
    public void aCursorsPointInTimeIsReleasedOnceAndForgotten() {
        AtomicInteger deletes = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qA", "1");
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 1000, answered -> { }, deletes::incrementAndGet));
        Assert.assertEquals("p", PointInTimes.get(cursor).get().getId());
        PointInTimes.release(cursor);
        PointInTimes.release(cursor);
        Assert.assertEquals(1, deletes.get());
        Assert.assertFalse(PointInTimes.get(cursor).isPresent());
    }

    @Test
    public void deletingAQueryReleasesTheTimesOfAllItsCursorsAndNoOthers() {
        AtomicInteger deletes = new AtomicInteger();
        PointInTimes.register(PointInTimes.cursorContext("qB", "1"), new PointInTimes.Handle("p1", 1000, answered -> { }, deletes::incrementAndGet));
        PointInTimes.register(PointInTimes.cursorContext("qB", "2"), new PointInTimes.Handle("p2", 1000, answered -> { }, deletes::incrementAndGet));
        PointInTimes.register(PointInTimes.cursorContext("qBB", "1"), new PointInTimes.Handle("p3", 1000, answered -> { }, () -> { }));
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
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 1000, answered -> { }, deletes::incrementAndGet));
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
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 600, answered -> { extensions.incrementAndGet(); answered.run(); }, () -> { }));
        Thread.sleep(210);
        PointInTimes.extend(cursor);
        Assert.assertEquals(1, extensions.get());
        PointInTimes.release(cursor);
    }

    @Test
    public void testPointInTimeIsNotExtendedOnceItIsReleasedOrForgotten() {
        AtomicInteger extensions = new AtomicInteger();
        String cursor = PointInTimes.cursorContext("qE", "3");
        PointInTimes.Handle handle = new PointInTimes.Handle("p", 0, answered -> { extensions.incrementAndGet(); answered.run(); }, () -> { });
        PointInTimes.register(cursor, handle);
        PointInTimes.extend(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals("no time between them", 2, extensions.get());
        PointInTimes.forget(cursor);
        PointInTimes.extend(cursor);
        PointInTimes.register(cursor, handle);
        PointInTimes.release(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals(2, extensions.get());
    }

    @Test
    public void testExtensionIsNotSentWhileTheLastOneIsNotAnswered() {
        List<Runnable> sent = new ArrayList<>();
        String cursor = PointInTimes.cursorContext("qE", "4");
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 0, sent::add, () -> { }));
        PointInTimes.extend(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals(1, sent.size());
        sent.get(0).run();
        PointInTimes.extend(cursor);
        Assert.assertEquals(2, sent.size());
        PointInTimes.release(cursor);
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
        PointInTimes.register(cursor, new PointInTimes.Handle("p", 3_600_000, answered -> { extensions.incrementAndGet(); answered.run(); }, () -> { }));
        PointInTimes.extend(cursor);
        PointInTimes.extend(cursor);
        Assert.assertEquals(0, extensions.get());
        PointInTimes.release(cursor);
    }
}
