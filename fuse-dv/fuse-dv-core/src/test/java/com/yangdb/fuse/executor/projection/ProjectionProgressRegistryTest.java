package com.yangdb.fuse.executor.projection;

/*-
 * #%L
 * fuse-dv-core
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

import com.yangdb.fuse.model.transport.ProjectionProgress;
import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class ProjectionProgressRegistryTest {

    @Test
    public void anUnknownQueryHasNoProgress() {
        Assert.assertFalse(new ProjectionProgressRegistry().get("nope").isPresent());
    }

    @Test
    public void everyBulkWriteIsCountedAndFinishingSetsTheState() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        Assert.assertEquals(ProjectionProgress.State.running, r.start("q1").getState());
        r.page("q1", 100, 0);
        r.page("q1", 50, 2);
        ProjectionProgress mid = r.get("q1").get();
        Assert.assertEquals(150, mid.getRows());
        Assert.assertEquals(2, mid.getPages());
        Assert.assertEquals(2, mid.getErrors());
        Assert.assertEquals(ProjectionProgress.State.running, mid.getState());
        Assert.assertNull(mid.getFinishedAt());

        r.done("q1", null, null);
        ProjectionProgress end = r.get("q1").get();
        Assert.assertEquals(ProjectionProgress.State.done, end.getState());
        Assert.assertNotNull(end.getFinishedAt());
        Assert.assertEquals("a reader's copy never changes under it", ProjectionProgress.State.running, mid.getState());
    }

    @Test
    public void testEveryPagesTimeIsAddedToItsPhase() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("q1");
        r.time("q1", 10, 20, 30);
        r.time("q1", 1, 2, 0);
        r.time("unknown", 5, 5, 5);
        ProjectionProgress p = r.get("q1").get();
        Assert.assertEquals(11, p.getReadNanos());
        Assert.assertEquals(22, p.getEngineNanos());
        Assert.assertEquals(30, p.getWriteNanos());
        Assert.assertFalse(r.get("unknown").isPresent());
    }

    @Test
    public void aFailureKeepsItsMessageAndAnotherQueryIsUntouched() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("a");
        r.start("b");
        r.page("a", 10, 0);
        r.failed("a", new IllegalStateException("bulk refused"));
        Assert.assertEquals(ProjectionProgress.State.failed, r.get("a").get().getState());
        Assert.assertEquals("bulk refused", r.get("a").get().getError());
        Assert.assertEquals(10, r.get("a").get().getRows());
        Assert.assertEquals(ProjectionProgress.State.running, r.get("b").get().getState());
    }

    @Test
    public void testFailureTextKeepsEveryCauseAndSuppressedErrorOnce() {
        RuntimeException shard = new IllegalStateException("No search context found for id [42]");
        RuntimeException top = new RuntimeException("all shards failed", shard);
        top.addSuppressed(new IllegalArgumentException("type=search_context_missing_exception"));
        ProjectionProgressRegistry r = new ProjectionProgressRegistry(1);
        r.start("a");
        r.failed("a", new RuntimeException("all shards failed", top));
        Assert.assertEquals("all shards failed; caused by: type=search_context_missing_exception; caused by: "
                + "No search context found for id [42]", r.get("a").get().getError());
        Assert.assertEquals("java.lang.IllegalStateException", ProjectionProgressRegistry.describe(new IllegalStateException()));
    }

    @Test
    public void aRestartedProjectionStartsFromZero() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("q");
        r.page("q", 5, 0);
        r.done("q", null, null);
        r.start("q");
        Assert.assertEquals(0, r.get("q").get().getRows());
        Assert.assertEquals(ProjectionProgress.State.running, r.get("q").get().getState());
    }

    @Test
    public void aTaskThatThrowsDoesNotKillThePool() throws Exception {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry(1);
        r.executor().submit(() -> { throw new IllegalStateException("boom"); });
        CountDownLatch ran = new CountDownLatch(1);
        AtomicReference<String> thread = new AtomicReference<>();
        r.executor().submit(() -> { thread.set(Thread.currentThread().getName()); ran.countDown(); });
        Assert.assertTrue(ran.await(5, TimeUnit.SECONDS));
        Assert.assertTrue(thread.get().startsWith("projection-drain-"));
    }

    @Test
    public void removeForgetsAFinishedRecordButNotARunningOne() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("running");
        r.start("finished");
        r.done("finished", null, null);
        Assert.assertFalse("a running drain keeps its record", r.remove("running"));
        Assert.assertTrue(r.remove("finished"));
        Assert.assertFalse(r.get("finished").isPresent());
        Assert.assertTrue(r.get("running").isPresent());
        Assert.assertFalse("an unknown query is a no-op", r.remove("nope"));
    }

    @Test
    public void expiryRemovesOnlyRecordsThatFinishedBeforeTheCutoff() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("old");
        r.done("old", null, null);
        r.start("running");
        long cutoff = System.currentTimeMillis() + 1;
        Assert.assertEquals(1, r.removeFinishedBefore(cutoff));
        Assert.assertFalse(r.get("old").isPresent());
        Assert.assertTrue(r.get("running").isPresent());
    }

    @Test
    public void finishedRecordsAreCappedOldestFirstAndRunningOnesAreKept() {
        ProjectionProgressRegistry r = new ProjectionProgressRegistry();
        r.start("running");
        for (int i = 0; i < ProjectionProgressRegistry.MAX_FINISHED + 5; i++) {
            r.start("q" + i);
            r.done("q" + i, null, null);
        }
        Assert.assertEquals(ProjectionProgressRegistry.MAX_FINISHED + 1, r.size());
        Assert.assertTrue(r.get("running").isPresent());
        Assert.assertTrue(r.get("q" + (ProjectionProgressRegistry.MAX_FINISHED + 4)).isPresent());
    }
}
