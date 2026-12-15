package com.yangdb.fuse.dispatcher.provision;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Q54: a scroll a cursor's search left open is cleared on the cluster when the cursor or its query is deleted.
 * Before, the cursor's clearScrolls() removed metrics that were never registered in the shared registry and cleared
 * nothing, so the scroll stayed open until its keep-alive ended.
 */
public class OpenScrollsTest {
    private final List<String> cleared = new ArrayList<>();

    @After
    public void tearDown() {
        OpenScrolls.release("q1.c1");
        OpenScrolls.release("q1.c10");
        OpenScrolls.release("q2.c1");
    }

    @Test
    public void testScrollOpenedByASearchIsClearedWhenItsCursorClearsScrolls() {
        MetricRegistry registry = new MetricRegistry();
        ScrollProvisioning search = new ScrollProvisioning.MetricRegistryScrollProvisioning(registry, "q1.c1");
        CursorRuntimeProvision cursor = new CursorRuntimeProvision.MetricRegistryCursorRuntimeProvision("q1.c1", registry);

        search.addScroll("s1", 60000, () -> cleared.add("s1"));

        assertEquals(1, cursor.getActiveScrolls());
        cursor.clearScrolls();
        assertEquals(List.of("s1"), cleared);
        assertEquals(0, cursor.getActiveScrolls());
    }

    @Test
    public void testScrollTheSearchClearedItselfIsNotClearedAgain() {
        MetricRegistry registry = new MetricRegistry();
        ScrollProvisioning search = new ScrollProvisioning.MetricRegistryScrollProvisioning(registry, "q1.c1");
        CursorRuntimeProvision cursor = new CursorRuntimeProvision.MetricRegistryCursorRuntimeProvision("q1.c1", registry);

        search.addScroll("s1", 60000, () -> cleared.add("s1"));
        search.clearScroll("s1");
        cursor.clearScrolls();

        assertEquals(List.of(), cleared);
    }

    @Test
    public void testClearingOneCursorLeavesAnotherCursorWithALongerIdAlone() {
        OpenScrolls.register("q1.c1", "s1", () -> cleared.add("s1"));
        OpenScrolls.register("q1.c10", "s10", () -> cleared.add("s10"));

        new CursorRuntimeProvision.MetricRegistryCursorRuntimeProvision("q1.c1", new MetricRegistry()).clearScrolls();

        assertEquals(List.of("s1"), cleared);
        assertEquals(1, OpenScrolls.count("q1.c10"));
    }

    @Test
    public void testDeletingAQueryClearsTheScrollsOfEveryOneOfItsCursors() {
        OpenScrolls.register("q1.c1", "s1", () -> cleared.add("s1"));
        OpenScrolls.register("q1.c10", "s10", () -> cleared.add("s10"));
        OpenScrolls.register("q2.c1", "s2", () -> cleared.add("s2"));

        new InMemoryResourceStore().deleteQueryResource("q1");

        assertEquals(2, cleared.size());
        assertEquals(0, OpenScrolls.count("q1.c1") + OpenScrolls.count("q1.c10"));
        assertEquals(1, OpenScrolls.count("q2.c1"));
    }

    @Test
    public void testAFailedClearDoesNotStopTheOthers() {
        OpenScrolls.register("q1.c1", "bad", () -> {
            throw new IllegalStateException("403");
        });
        OpenScrolls.register("q1.c1", "s1", () -> cleared.add("s1"));

        assertEquals(2, OpenScrolls.release("q1.c1"));
        assertEquals(List.of("s1"), cleared);
        assertEquals(0, OpenScrolls.count("q1.c1"));
    }
}
