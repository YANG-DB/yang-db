package com.yangdb.fuse.unipop.converter;

import com.yangdb.fuse.dispatcher.provision.ScrollProvisioning;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import org.apache.lucene.search.TotalHits;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.opensearch.action.ListenableActionFuture;
import org.opensearch.OpenSearchStatusException;
import org.opensearch.action.search.ClearScrollRequestBuilder;
import org.opensearch.action.search.ClearScrollResponse;
import org.opensearch.core.rest.RestStatus;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.search.SearchScrollRequestBuilder;
import org.opensearch.action.search.SearchType;
import org.opensearch.transport.client.Client;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.search.builder.SearchSourceBuilder;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opensearch.index.query.QueryBuilder;
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchHits;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 7.3: a search is read with one plain request when its first page isn't full; a scroll is opened only after
 * a full page, never returns a hit twice, and is always cleared.
 */
public class SearchHitScrollIterableTest {
    private static final int PAGE = 3;

    private Client client;
    private SearchRequestBuilder search;
    private SearchScrollRequestBuilder scroll;
    private ClearScrollRequestBuilder clear;
    private ScrollProvisioning provisioning;
    private SearchOrderProvider order;

    @Before
    public void setUp() {
        client = mock(Client.class);
        search = mock(SearchRequestBuilder.class, RETURNS_SELF);
        scroll = mock(SearchScrollRequestBuilder.class, RETURNS_SELF);
        clear = mock(ClearScrollRequestBuilder.class, RETURNS_SELF);
        provisioning = mock(ScrollProvisioning.class);
        order = mock(SearchOrderProvider.class);
        when(order.getSort(any())).thenReturn(SearchOrderProvider.EMPTY);
        when(order.getSearchType(any())).thenReturn(SearchType.DEFAULT);
        when(search.request()).thenReturn(new SearchRequest());
        when(client.prepareSearchScroll(anyString())).thenReturn(scroll);
        when(client.prepareClearScroll()).thenReturn(clear);
        ClearScrollResponse clearResponse = mock(ClearScrollResponse.class);
        ListenableActionFuture<ClearScrollResponse> cleared = future(clearResponse);
        when(clear.execute()).thenReturn(cleared);
    }

    @Test
    public void smallResultIsOnePlainSearchWithoutScroll() {
        ListenableActionFuture<SearchResponse> page = page(null, hits(0, 2));
        when(search.execute()).thenReturn(page);

        assertEquals(ids(0, 2), read(Long.MAX_VALUE));

        verify(search, times(1)).execute();
        verify(search, never()).setScroll(any(TimeValue.class));
        verify(client, never()).prepareSearchScroll(anyString());
        verify(client, never()).prepareClearScroll();
        verify(search).setSize(PAGE);
    }

    @Test
    public void fullPageThatIsTheWholeResultOpensNoScroll() {
        ListenableActionFuture<SearchResponse> page = exactPage(hits(0, PAGE), PAGE);
        when(search.execute()).thenReturn(page);

        assertEquals(ids(0, PAGE), read(Long.MAX_VALUE));

        verify(search, times(1)).execute();
        verify(search, never()).setScroll(any(TimeValue.class));
        verify(client, never()).prepareClearScroll();
    }

    @Test
    public void limitBelowThePageSizeIsOnePlainSearch() {
        ListenableActionFuture<SearchResponse> page = page(null, hits(0, 2));
        when(search.execute()).thenReturn(page);

        assertEquals(ids(0, 2), read(2));

        verify(search).setSize(2);
        verify(search, times(1)).execute();
        verify(client, never()).prepareSearchScroll(anyString());
    }

    @Test
    public void fullPageFallsBackToAScrollThatSkipsHitsAlreadyReturned() {
        // plain page: 0,1,2 (full); the scroll then returns 2,0,3 / 1,4 / nothing
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", new SearchHit[]{hit(2), hit(0), hit(3)});
        ListenableActionFuture<SearchResponse> second = page("s1", new SearchHit[]{hit(1), hit(4)});
        ListenableActionFuture<SearchResponse> empty = page("s1", new SearchHit[0]);
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(second, empty);

        assertEquals(ids(0, 5), read(Long.MAX_VALUE));

        verify(search).setScroll(any(TimeValue.class));
        // the scroll leaves out the first page's documents, per index
        ArgumentCaptor<QueryBuilder> query = ArgumentCaptor.forClass(QueryBuilder.class);
        verify(search).setQuery(query.capture());
        BoolQueryBuilder rest = (BoolQueryBuilder) query.getValue();
        assertEquals(1, rest.mustNot().size());
        assertTrue(rest.mustNot().get(0).toString().contains("\"_index\""));
        verify(client, times(2)).prepareSearchScroll("s1");
        verify(clear).addScrollId("s1");
        verify(provisioning).clearScroll("s1");
    }

    @Test
    public void testRefusedScrollClearDoesNotFailTheAnswer() {
        // AWS smoke run 8: the engine role lacked indices:data/read/scroll/clear, the 403 came out of the clear and
        // failed a query whose rows had all been read
        failTheClear();
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", new SearchHit[]{hit(2), hit(0), hit(3)});
        ListenableActionFuture<SearchResponse> second = page("s1", new SearchHit[]{hit(1), hit(4)});
        ListenableActionFuture<SearchResponse> empty = page("s1", new SearchHit[0]);
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(second, empty);

        assertEquals(ids(0, 5), read(Long.MAX_VALUE));

        verify(clear).addScrollId("s1");
        verify(provisioning).clearScroll("s1");
    }

    @Test
    public void testRefusedScrollClearAfterTheLimitStillReturnsTheRows() {
        failTheClear();
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", hits(0, 3));
        ListenableActionFuture<SearchResponse> next = page("s1", new SearchHit[]{hit(3), hit(4), hit(5)});
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(next);

        assertEquals(ids(0, 4), read(4));

        verify(client, times(1)).prepareClearScroll();
    }

    @Test
    public void scrollStoppedByTheLimitIsCleared() {
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", hits(0, 3));
        ListenableActionFuture<SearchResponse> next = page("s1", new SearchHit[]{hit(3), hit(4), hit(5)});
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(next);

        assertEquals(ids(0, 4), read(4));

        verify(clear).addScrollId("s1");
        verify(client, times(1)).prepareClearScroll();
    }

    @Test
    public void testFailedScrollPageClearsTheScrollAndRethrows() {
        // Q54: a scroll page refused by the cluster (429) ended the search with its scroll still open on the cluster
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", new SearchHit[]{hit(3), hit(4), hit(5)});
        ListenableActionFuture<SearchResponse> refused = future(null);
        when(refused.actionGet()).thenThrow(new OpenSearchStatusException("rejected", RestStatus.TOO_MANY_REQUESTS));
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(refused);

        List<String> out = new ArrayList<>();
        try {
            new SearchHitScrollIterable(client, provisioning, search, order, Long.MAX_VALUE, PAGE, 60000)
                    .forEach(h -> out.add(h.getId()));
            org.junit.Assert.fail("the refused page must fail the search");
        } catch (OpenSearchStatusException e) {
            assertEquals(RestStatus.TOO_MANY_REQUESTS, e.status());
        }

        assertEquals(ids(0, 6), out);
        verify(clear).addScrollId("s1");
        verify(provisioning).clearScroll("s1");
    }

    @Test
    public void testScrollLeftBeforeItsEndRegistersAClearForItsCursor() {
        // Q54: a reader that stops early (a full page, a budget) leaves the scroll open; its cursor's delete clears it
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", new SearchHit[]{hit(3), hit(4), hit(5)});
        when(search.execute()).thenReturn(plain, first);

        java.util.Iterator<SearchHit> it = new SearchHitScrollIterable(client, provisioning, search, order,
                Long.MAX_VALUE, PAGE, 60000).iterator();
        for (int i = 0; i < 4; i++) {
            it.next(); // the plain page and the first scroll hit, then the reader stops
        }

        ArgumentCaptor<Runnable> clearIt = ArgumentCaptor.forClass(Runnable.class);
        verify(provisioning).addScroll(Mockito.eq("s1"), Mockito.anyLong(), clearIt.capture());
        verify(client, never()).prepareClearScroll();

        clearIt.getValue().run();

        verify(clear).addScrollId("s1");
        verify(clear).execute();
    }

    @Test
    public void consistentCursorReadsItsPointInTimeWithSearchAfterAndNoScroll() {
        SearchRequest request = new SearchRequest("dragon", "idx_fire_*").source(new SearchSourceBuilder());
        when(search.request()).thenReturn(request);
        when(provisioning.pointInTime()).thenReturn(java.util.Optional.of(new PointInTimes.Handle("pit-1", 60000, () -> { })));
        ListenableActionFuture<SearchResponse> first = page(null, sorted(hits(0, PAGE)));
        ListenableActionFuture<SearchResponse> second = page(null, sorted(hits(3, 5)));
        when(search.execute()).thenReturn(first, second);

        assertEquals(ids(0, 5), read(Long.MAX_VALUE));

        // the PIT fixes the indices: the request names none, and filters on _index instead
        assertEquals(0, request.indices().length);
        ArgumentCaptor<QueryBuilder> query = ArgumentCaptor.forClass(QueryBuilder.class);
        verify(search).setQuery(query.capture());
        String filter = query.getValue().toString();
        assertTrue(filter.contains("\"_index\"") && filter.contains("idx_fire_*") && filter.contains("dragon"));
        assertEquals("pit-1", request.source().pointInTimeBuilder().getId());
        // the second page continues after the first page's last hit
        assertEquals(java.util.Arrays.asList(2), java.util.Arrays.asList(request.source().searchAfter()));
        verify(search).addSort("_doc", org.opensearch.search.sort.SortOrder.ASC);
        verify(search).addSort("_index", org.opensearch.search.sort.SortOrder.ASC);
        verify(search).addSort("_id", org.opensearch.search.sort.SortOrder.ASC);
        verify(search, never()).setScroll(any(TimeValue.class));
        verify(client, never()).prepareSearchScroll(anyString());
        verify(client, never()).prepareClearScroll();
    }

    @Test
    public void testBelowTheEngineCapReturnsEveryHitAndNoBreach() {
        // Q69: a step with no limit reads up to the engine's cap; fewer hits than the cap is the whole answer
        ListenableActionFuture<SearchResponse> page = page(null, hits(0, 2));
        when(search.execute()).thenReturn(page);
        AtomicInteger breaches = new AtomicInteger();

        assertEquals(ids(0, 2), readCapped(10, breaches::incrementAndGet));

        assertEquals(0, breaches.get());
    }

    @Test
    public void testExactlyAtTheEngineCapWithNoMoreHitsIsNoBreach() {
        // Q69: the cap (6) ends on a page boundary; one more page shows nothing is left, so the answer is complete
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", hits(3, 6));
        ListenableActionFuture<SearchResponse> empty = page("s1", new SearchHit[0]);
        when(search.execute()).thenReturn(plain, first);
        when(scroll.execute()).thenReturn(empty);
        AtomicInteger breaches = new AtomicInteger();

        assertEquals(ids(0, 6), readCapped(6, breaches::incrementAndGet));

        assertEquals(0, breaches.get());
        verify(client, times(1)).prepareSearchScroll("s1");
        verify(clear).addScrollId("s1");
    }

    @Test
    public void testExactlyAtTheEngineCapOnTheFirstPageIsNoBreach() {
        // Q69: a first page as large as the cap (3) is followed by one more search, which finds nothing left
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> rest = page("s1", hits(0, 3));
        ListenableActionFuture<SearchResponse> empty = page("s1", new SearchHit[0]);
        when(search.execute()).thenReturn(plain, rest);
        when(scroll.execute()).thenReturn(empty);
        AtomicInteger breaches = new AtomicInteger();

        assertEquals(ids(0, 3), readCapped(3, breaches::incrementAndGet));

        assertEquals(0, breaches.get());
    }

    @Test
    public void testPastTheEngineCapReturnsTheCappedHitsThenBreachesOnce() {
        // Q69: before the fix the search ended at the cap (4) in silence, with 5 left unread and no flag
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", hits(3, 6));
        when(search.execute()).thenReturn(plain, first);
        AtomicInteger breaches = new AtomicInteger();
        List<String> out = new ArrayList<>();

        SearchHitScrollIterable capped = new SearchHitScrollIterable(client, provisioning, search, order, 4, PAGE, 60000);
        capped.onLimitPassed(breaches::incrementAndGet);
        java.util.Iterator<SearchHit> it = capped.iterator();
        while (it.hasNext()) {
            out.add(it.next().getId());
            assertEquals("the breach comes after the last capped hit, not before", 0, breaches.get());
        }

        assertEquals(ids(0, 4), out);
        assertEquals(1, breaches.get());
        assertTrue(!it.hasNext());
        assertEquals(1, breaches.get());
        verify(clear).addScrollId("s1");
    }

    @Test
    public void testAtTheEngineCapHitsAlreadyReturnedAreNotABreachButANewOneIs() {
        // Q69: after a first page as large as the cap (3), a scroll page of hits already returned is not past the cap;
        // the next page's new hit is
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> dupes = page("s1", hits(0, 3));
        ListenableActionFuture<SearchResponse> fresh = page("s1", new SearchHit[]{hit(3)});
        when(search.execute()).thenReturn(plain, dupes);
        when(scroll.execute()).thenReturn(fresh);
        AtomicInteger breaches = new AtomicInteger();

        assertEquals(ids(0, 3), readCapped(3, breaches::incrementAndGet));

        assertEquals(1, breaches.get());
        verify(clear).addScrollId("s1");
    }

    @Test
    public void testPastTheEngineCapARefusalClearsTheScrollFirst() {
        // Q69: onBreach fail: the breach throws once the capped hits are read, and the scroll is already cleared
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> first = page("s1", hits(3, 6));
        when(search.execute()).thenReturn(plain, first);
        List<String> out = new ArrayList<>();

        SearchHitScrollIterable capped = new SearchHitScrollIterable(client, provisioning, search, order, 4, PAGE, 60000);
        capped.onLimitPassed(() -> {
            throw new IllegalStateException("refused");
        });
        try {
            capped.forEach(h -> out.add(h.getId()));
            org.junit.Assert.fail("a hit past the cap must be refused");
        } catch (IllegalStateException e) {
            assertEquals("refused", e.getMessage());
        }

        assertEquals(ids(0, 4), out);
        verify(clear).addScrollId("s1");
        verify(provisioning).clearScroll("s1");
    }

    @Test
    public void testPastTheEngineCapOnAPointInTimeBreaches() {
        // Q69: the consistent cursor's search_after reading ends at the cap the same way
        SearchRequest request = new SearchRequest("dragon").source(new SearchSourceBuilder());
        when(search.request()).thenReturn(request);
        when(provisioning.pointInTime()).thenReturn(java.util.Optional.of(new PointInTimes.Handle("pit-1", 60000, () -> { })));
        ListenableActionFuture<SearchResponse> first = page(null, sorted(hits(0, PAGE)));
        ListenableActionFuture<SearchResponse> second = page(null, sorted(hits(3, 6)));
        ListenableActionFuture<SearchResponse> empty = page(null, new SearchHit[0]);
        when(search.execute()).thenReturn(first, second, empty);
        AtomicInteger pastCap = new AtomicInteger();
        AtomicInteger atCap = new AtomicInteger();

        // a page that ends at the cap (3) is followed by one more: here it holds rows, so the cap is passed
        assertEquals(ids(0, 3), readCapped(3, pastCap::incrementAndGet));
        assertEquals(1, pastCap.get());

        // the same cap with nothing after it: complete, no breach
        when(search.execute()).thenReturn(first, empty);
        request.source(new SearchSourceBuilder());
        assertEquals(ids(0, 3), readCapped(3, atCap::incrementAndGet));
        assertEquals(0, atCap.get());
    }

    @Test
    public void testAnAskedLimitStillEndsTheSearchInSilence() {
        // a limit the query asked for (no listener) is the answer's size, not a breach: one scroll page, no more
        ListenableActionFuture<SearchResponse> plain = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> rest = page("s1", hits(0, 3));
        when(search.execute()).thenReturn(plain, rest);

        assertEquals(ids(0, 3), read(3));

        verify(search, times(1)).execute();
        verify(client, never()).prepareSearchScroll(anyString());
    }

    /** hits with sort values, as a sorted (PIT) search returns them */
    /** F18: a shard that failed, or a time limit, would make a count too low without saying so; rows stay as they were */
    @Test
    public void testUnderAnAggregateAnIncompletePageIsAnError() {
        for (boolean timedOut : new boolean[]{false, true}) {
            SearchResponse incomplete = response(null, hits(0, 2), null);
            when(incomplete.getFailedShards()).thenReturn(timedOut ? 0 : 1);
            when(incomplete.getTotalShards()).thenReturn(5);
            when(incomplete.isTimedOut()).thenReturn(timedOut);
            ListenableActionFuture<SearchResponse> page = future(incomplete);
            when(search.execute()).thenReturn(page);

            assertEquals("rows come as before", ids(0, 2), read(100));
            assertEquals(ids(0, 2), new BudgetScope(new TraversalBudget()).run(() -> read(100)));
            try {
                new BudgetScope(new TraversalBudget()).forAggregate().run(() -> read(100));
                fail("expected an error");
            } catch (FuseError.FuseErrorException e) {
                assertEquals("Incomplete search", e.getError().getErrorCode());
                assertTrue(e.getMessage(), e.getMessage().contains(timedOut ? "timed out" : "1 of 5 shards failed"));
            }
        }
    }

    @Test
    public void testUnderAnAggregateAnIncompleteScrollPageIsAnError() {
        SearchResponse incomplete = response("s1", hits(3, 6), null);
        when(incomplete.getFailedShards()).thenReturn(1);
        ListenableActionFuture<SearchResponse> first = page(null, hits(0, 3));
        ListenableActionFuture<SearchResponse> second = future(incomplete);
        when(search.execute()).thenReturn(first, second);
        try {
            new BudgetScope(new TraversalBudget()).forAggregate().run(() -> read(100));
            fail("expected an error");
        } catch (FuseError.FuseErrorException e) {
            assertEquals("Incomplete search", e.getError().getErrorCode());
        }
    }

    private static SearchHit[] sorted(SearchHit[] hits) {
        for (SearchHit hit : hits) {
            hit.sortValues(new Object[]{Integer.parseInt(hit.getId())},
                    new org.opensearch.search.DocValueFormat[]{org.opensearch.search.DocValueFormat.RAW});
        }
        return hits;
    }

    private List<String> read(long limit) {
        List<String> out = new ArrayList<>();
        new SearchHitScrollIterable(client, provisioning, search, order, limit, PAGE, 60000)
                .forEach(h -> out.add(h.getId()));
        return out;
    }

    private List<String> readCapped(long cap, Runnable limitPassed) {
        List<String> out = new ArrayList<>();
        SearchHitScrollIterable capped = new SearchHitScrollIterable(client, provisioning, search, order, cap, PAGE, 60000);
        capped.onLimitPassed(limitPassed);
        capped.forEach(h -> out.add(h.getId()));
        return out;
    }

    private static List<String> ids(int from, int to) {
        return IntStream.range(from, to).mapToObj(String::valueOf).collect(Collectors.toList());
    }

    private static SearchHit hit(int id) {
        return new SearchHit(id, String.valueOf(id), null, null);
    }

    private static SearchHit[] hits(int from, int to) {
        return IntStream.range(from, to).mapToObj(SearchHitScrollIterableTest::hit).toArray(SearchHit[]::new);
    }

    private static ListenableActionFuture<SearchResponse> page(String scrollId, SearchHit[] hits) {
        SearchResponse response = response(scrollId, hits, new TotalHits(hits.length, TotalHits.Relation.GREATER_THAN_OR_EQUAL_TO));
        return future(response);
    }

    private static ListenableActionFuture<SearchResponse> exactPage(SearchHit[] hits, long total) {
        SearchResponse response = response(null, hits, new TotalHits(total, TotalHits.Relation.EQUAL_TO));
        return future(response);
    }

    private static SearchResponse response(String scrollId, SearchHit[] hits, TotalHits total) {
        SearchResponse response = mock(SearchResponse.class);
        when(response.getScrollId()).thenReturn(scrollId);
        when(response.getHits()).thenReturn(
                new SearchHits(hits, total, 1f));
        return response;
    }

    private void failTheClear() {
        ListenableActionFuture<ClearScrollResponse> refused = future(null);
        when(refused.actionGet()).thenThrow(new OpenSearchStatusException(
                "no permissions for [indices:data/read/scroll/clear]", RestStatus.FORBIDDEN));
        when(clear.execute()).thenReturn(refused);
    }

    @SuppressWarnings("unchecked")
    private static <T> ListenableActionFuture<T> future(T value) {
        ListenableActionFuture<T> future = mock(ListenableActionFuture.class);
        when(future.actionGet()).thenReturn(value);
        return future;
    }
}
