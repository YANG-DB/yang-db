package com.yangdb.fuse.executor.opensearch;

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

import com.yangdb.fuse.model.profile.ProfileScope;
import org.apache.lucene.search.TotalHits;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.search.ClearScrollAction;
import org.opensearch.action.search.CreatePitAction;
import org.opensearch.action.search.DeletePitAction;
import org.opensearch.action.search.MultiSearchAction;
import org.opensearch.action.search.MultiSearchResponse;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.search.SearchScrollAction;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.FilterClient;

/**
 * F3 (docs/revival/F3_PROFILE.md): counts the OpenSearch requests of a profiled call. It wraps the client that sends
 * them, under the logging and timeout decorators, so every request any of them makes passes here once, whichever
 * builder made it. When the call is not profiled ({@link ProfileScope#current()} is null) a request goes straight to
 * the wrapped client: the same request and listener objects, nothing allocated, no clock read.
 * <p>
 * When it is, a request of a counted kind (search, scroll, clearScroll, msearch, count, pit) is counted as it is sent,
 * on the calling thread, and its time, {@code took}, hits and total hits are added when the response arrives.
 * Other requests (get, index, bulk, admin) are not counted.
 */
public class ProfilingClient extends FilterClient {
    public static final String SEARCH = "search";
    public static final String SCROLL = "scroll";
    public static final String CLEAR_SCROLL = "clearScroll";
    public static final String MSEARCH = "msearch";
    public static final String COUNT = "count";
    public static final String PIT = "pit";

    public ProfilingClient(Client in) {
        super(in);
    }

    @Override
    protected <Request extends ActionRequest, Response extends ActionResponse> void doExecute(
            ActionType<Response> action, Request request, ActionListener<Response> listener) {
        ProfileScope scope = ProfileScope.current();
        String kind = scope == null ? null : kind(action, request);
        if (kind == null) {
            in().execute(action, request, listener);
            return;
        }
        ProfileScope.Sent sent = scope.sent(kind);
        in().execute(action, request, new ActionListener<Response>() {
            @Override
            public void onResponse(Response response) {
                record(scope, sent, response);
                listener.onResponse(response);
            }

            @Override
            public void onFailure(Exception e) {
                scope.failed(sent);
                listener.onFailure(e);
            }
        });
    }

    /** the kind a request is counted as, or null when it is not counted */
    static String kind(ActionType<?> action, ActionRequest request) {
        if (action == SearchAction.INSTANCE) {
            SearchRequest search = (SearchRequest) request;
            // a search for the number of matches only: the planner's count estimates
            return search.source() != null && search.source().size() == 0 ? COUNT : SEARCH;
        }
        if (action == SearchScrollAction.INSTANCE) {
            return SCROLL;
        }
        if (action == ClearScrollAction.INSTANCE) {
            return CLEAR_SCROLL;
        }
        if (action == MultiSearchAction.INSTANCE) {
            return MSEARCH;
        }
        if (action == CreatePitAction.INSTANCE || action == DeletePitAction.INSTANCE) {
            return PIT;
        }
        return null;
    }

    static void record(ProfileScope scope, ProfileScope.Sent sent, ActionResponse response) {
        long took = 0;
        long hits = 0;
        long totalHits = 0;
        if (response instanceof SearchResponse) {
            SearchResponse search = (SearchResponse) response;
            took = search.getTook() == null ? 0 : search.getTook().millis();
            hits = hits(search);
            totalHits = totalHits(search);
        } else if (response instanceof MultiSearchResponse) {
            MultiSearchResponse multi = (MultiSearchResponse) response;
            took = multi.getTook() == null ? 0 : multi.getTook().millis();
            for (MultiSearchResponse.Item item : multi.getResponses()) {
                if (item.getResponse() != null) {
                    hits += hits(item.getResponse());
                    totalHits += totalHits(item.getResponse());
                }
            }
        }
        scope.received(sent, took, hits, totalHits);
    }

    private static long hits(SearchResponse search) {
        return search.getHits() == null || search.getHits().getHits() == null ? 0 : search.getHits().getHits().length;
    }

    private static long totalHits(SearchResponse search) {
        TotalHits total = search.getHits() == null ? null : search.getHits().getTotalHits();
        return total == null ? 0 : total.value();
    }
}
