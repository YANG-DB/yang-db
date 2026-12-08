package com.yangdb.fuse.executor.opensearch;

import org.apache.lucene.search.TotalHits;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.search.ClearScrollAction;
import org.opensearch.action.search.ClearScrollResponse;
import org.opensearch.action.search.MultiSearchAction;
import org.opensearch.action.search.MultiSearchResponse;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.search.SearchScrollAction;
import org.opensearch.action.search.ShardSearchFailure;
import org.opensearch.common.settings.Settings;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchHits;
import org.opensearch.search.internal.InternalSearchResponse;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.support.AbstractClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * F3 test double: counts the requests that reach it and what it was handed. Without a delegate it answers every
 * search and scroll with {@link #hits} hits (of {@link #totalHits}) and {@code took} {@link #took}; with one, it passes
 * them on.
 */
public class CountingClient extends AbstractClient {
    public final List<Object> requests = Collections.synchronizedList(new ArrayList<>());
    public final List<Object> listeners = Collections.synchronizedList(new ArrayList<>());
    public int hits = 2;
    public long totalHits = 5;
    public long took = 3;
    public boolean fail;
    private final Client delegate;

    public CountingClient() {
        super(Settings.EMPTY, null);
        this.delegate = null;
    }

    public CountingClient(Client delegate) {
        super(delegate.settings(), delegate.threadPool());
        this.delegate = delegate;
    }

    /** the number of search, scroll, clearScroll and msearch requests received */
    public int searches() {
        synchronized (requests) {
            return (int) requests.stream().filter(r -> r instanceof org.opensearch.action.search.SearchRequest
                    || r instanceof org.opensearch.action.search.SearchScrollRequest
                    || r instanceof org.opensearch.action.search.ClearScrollRequest
                    || r instanceof org.opensearch.action.search.MultiSearchRequest).count();
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    protected <Request extends ActionRequest, Response extends ActionResponse> void doExecute(
            ActionType<Response> action, Request request, ActionListener<Response> listener) {
        requests.add(request);
        listeners.add(listener);
        if (delegate != null) {
            delegate.execute(action, request, listener);
            return;
        }
        if (fail) {
            listener.onFailure(new IllegalStateException("no cluster"));
            return;
        }
        if (action == SearchAction.INSTANCE || action == SearchScrollAction.INSTANCE) {
            listener.onResponse((Response) searchResponse());
        } else if (action == MultiSearchAction.INSTANCE) {
            listener.onResponse((Response) new MultiSearchResponse(new MultiSearchResponse.Item[]{
                    new MultiSearchResponse.Item(searchResponse(), null),
                    new MultiSearchResponse.Item(null, new IllegalStateException("one failed")),
                    new MultiSearchResponse.Item(searchResponse(), null)}, took));
        } else if (action == ClearScrollAction.INSTANCE) {
            listener.onResponse((Response) new ClearScrollResponse(true, 1));
        } else {
            listener.onFailure(new UnsupportedOperationException(action.name()));
        }
    }

    public SearchResponse searchResponse() {
        SearchHit[] array = new SearchHit[hits];
        for (int i = 0; i < hits; i++) {
            array[i] = new SearchHit(i);
        }
        SearchHits searchHits = new SearchHits(array, new TotalHits(totalHits, TotalHits.Relation.EQUAL_TO), 1f);
        return new SearchResponse(new InternalSearchResponse(searchHits, null, null, null, false, null, 1),
                null, 1, 1, 0, took, ShardSearchFailure.EMPTY_ARRAY, SearchResponse.Clusters.EMPTY);
    }

    @Override
    public void close() {
    }
}
