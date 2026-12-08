package com.yangdb.fuse.executor.opensearch;

import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.profile.QueryProfile;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.action.get.GetRequest;
import org.opensearch.action.search.ClearScrollRequest;
import org.opensearch.action.search.MultiSearchRequest;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.search.SearchScrollRequest;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.search.builder.SearchSourceBuilder;
import org.opensearch.transport.client.Client;

import java.util.Map;

/** F3 (docs/revival/F3_PROFILE.md): the requests a profiled call sends are counted, and nothing else changes */
public class ProfilingClientTest {
    private final CountingClient counting = new CountingClient();
    private final Client client = new ProfilingClient(counting);

    @After
    public void closeLeftOver() {
        ProfileScope scope = ProfileScope.current();
        if (scope != null) {
            scope.close();
        }
    }

    /** off: the wrapped client gets the very request and listener objects, so nothing is allocated on the way */
    @Test
    public void testWithoutAScopeTheRequestAndListenerPassUnchanged() {
        SearchRequest request = new SearchRequest("dragon");
        PlainActionFuture<SearchResponse> listener = PlainActionFuture.newFuture();
        client.execute(SearchAction.INSTANCE, request, listener);
        Assert.assertSame(request, counting.requests.get(0));
        Assert.assertSame(listener, counting.listeners.get(0));
        Assert.assertEquals(2, listener.actionGet().getHits().getHits().length);
    }

    /** a request that is not a search is passed unchanged even when profiling */
    @Test
    public void testANonSearchRequestIsNotCounted() {
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        PlainActionFuture<org.opensearch.action.get.GetResponse> listener = PlainActionFuture.newFuture();
        client.get(new GetRequest("dragon", "1"), listener);
        Assert.assertSame(listener, counting.listeners.get(0));
        Assert.assertEquals(0, scope.toProfile().getTotals().getRequests());
    }

    /** the profile's request count is what the test double received, by kind */
    @Test
    public void testTheProfileCountsTheRequestsSent() {
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        client.prepareSearch("dragon").get();
        client.prepareSearch("dragon").setSize(0).get();
        client.prepareSearchScroll("s1").get();
        client.prepareClearScroll().addScrollId("s1").get();
        client.multiSearch(new MultiSearchRequest().add(new SearchRequest("a")).add(new SearchRequest("b"))).actionGet();
        scope.close();

        QueryProfile profile = scope.toProfile();
        Map<String, Integer> kinds = profile.getUnattributed().getRequests();
        Assert.assertEquals(Integer.valueOf(1), kinds.get(ProfilingClient.SEARCH));
        Assert.assertEquals(Integer.valueOf(1), kinds.get(ProfilingClient.COUNT));
        Assert.assertEquals(Integer.valueOf(1), kinds.get(ProfilingClient.SCROLL));
        Assert.assertEquals(Integer.valueOf(1), kinds.get(ProfilingClient.CLEAR_SCROLL));
        Assert.assertEquals(Integer.valueOf(1), kinds.get(ProfilingClient.MSEARCH));
        Assert.assertEquals(counting.searches(), profile.getTotals().getRequests());
        // 2 hits per search and scroll, and per answered item of the msearch (one of three failed)
        Assert.assertEquals(2 * 3 + 2 * 2, profile.getTotals().getHits());
        Assert.assertEquals(3 * 4, profile.getTotals().getOpensearchMs());
    }

    @Test
    public void testAFailedRequestIsCountedAndPassedOn() {
        counting.fail = true;
        ProfileScope scope = ProfileScope.open(ProfileScope.RUN);
        try {
            client.prepareSearch("dragon").get();
            Assert.fail("the failure is passed on");
        } catch (RuntimeException expected) {
            // the caller sees it
        }
        Assert.assertEquals(1, scope.toProfile().getTotals().getRequests());
        Assert.assertEquals(0, scope.toProfile().getTotals().getHits());
    }

    @Test
    public void testKinds() {
        Assert.assertEquals(ProfilingClient.SEARCH, ProfilingClient.kind(SearchAction.INSTANCE, new SearchRequest()));
        Assert.assertEquals(ProfilingClient.SEARCH, ProfilingClient.kind(SearchAction.INSTANCE,
                new SearchRequest().source(new SearchSourceBuilder().size(10))));
        Assert.assertEquals(ProfilingClient.COUNT, ProfilingClient.kind(SearchAction.INSTANCE,
                new SearchRequest().source(new SearchSourceBuilder().size(0))));
        Assert.assertEquals(ProfilingClient.SCROLL, ProfilingClient.kind(org.opensearch.action.search.SearchScrollAction.INSTANCE, new SearchScrollRequest("s")));
        Assert.assertEquals(ProfilingClient.CLEAR_SCROLL, ProfilingClient.kind(org.opensearch.action.search.ClearScrollAction.INSTANCE, new ClearScrollRequest()));
        Assert.assertEquals(ProfilingClient.PIT, ProfilingClient.kind(org.opensearch.action.search.CreatePitAction.INSTANCE, null));
        Assert.assertEquals(ProfilingClient.PIT, ProfilingClient.kind(org.opensearch.action.search.DeletePitAction.INSTANCE, null));
        Assert.assertNull(ProfilingClient.kind(org.opensearch.action.get.GetAction.INSTANCE, new GetRequest()));
    }
}
