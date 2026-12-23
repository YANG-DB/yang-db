package com.yangdb.fuse.executor.ontology.schema.load;

import org.mockito.Mockito;
import org.opensearch.action.bulk.BulkAction;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexAction;
import org.opensearch.action.index.IndexRequestBuilder;
import org.opensearch.action.support.PlainActionFuture;
import org.opensearch.core.action.ActionListener;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;

import static org.mockito.Matchers.any;

/** a client whose bulks are answered by the test: {@code onBulk} gets each one, sent or sent again, with its listener */
public class BulkClient {
    public final Client client = Mockito.mock(Client.class);
    /** the ids of each bulk, in the order they were sent */
    public final List<List<String>> sent = Collections.synchronizedList(new ArrayList<>());

    @SuppressWarnings("unchecked")
    public BulkClient(BiConsumer<BulkRequest, ActionListener<BulkResponse>> onBulk) {
        Mockito.when(client.prepareBulk()).thenAnswer(i -> new BulkRequestBuilder(client, BulkAction.INSTANCE));
        Mockito.when(client.prepareIndex()).thenAnswer(i -> new IndexRequestBuilder(client, IndexAction.INSTANCE));
        Mockito.doAnswer(i -> {
            BulkRequest request = (BulkRequest) i.getArguments()[1];
            sent.add(ids(request));
            onBulk.accept(request, (ActionListener<BulkResponse>) i.getArguments()[2]);
            return null;
        }).when(client).execute(any(), any(), any());
        Mockito.when(client.bulk(any(BulkRequest.class))).thenAnswer(i -> {
            BulkRequest request = (BulkRequest) i.getArguments()[0];
            sent.add(ids(request));
            PlainActionFuture<BulkResponse> answer = PlainActionFuture.newFuture();
            onBulk.accept(request, answer);
            return answer;
        });
    }

    public static List<String> ids(BulkRequest request) {
        List<String> ids = new ArrayList<>();
        request.requests().forEach(r -> ids.add(r.id()));
        return ids;
    }
}
