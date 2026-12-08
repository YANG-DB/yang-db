package com.yangdb.fuse.executor.ontology.schema.load;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.opensearch.action.DocWriteRequest;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexResponse;
import org.opensearch.core.index.shard.ShardId;
import org.opensearch.core.concurrency.OpenSearchRejectedExecutionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** shared builders of the F10a loader tests */
final class LoadTestSupport {
    private LoadTestSupport() {
    }

    static DataTransformerContext<Object> context(int entities, int relations) {
        DataTransformerContext<Object> context = new DataTransformerContext<>(new com.fasterxml.jackson.databind.ObjectMapper());
        for (int i = 0; i < entities; i++)
            context.getEntities().add(doc("e" + i, "Dragon"));
        for (int i = 0; i < relations; i++)
            context.getRelations().add(doc("r" + i, "Fire"));
        return context;
    }

    static DocumentBuilder doc(String id, String type) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", id);
        node.put("name", "name-" + id);
        return new DocumentBuilder(node, id, type, Optional.empty());
    }

    static BulkItemResponse ok(int position, String id) {
        return new BulkItemResponse(position, DocWriteRequest.OpType.INDEX,
                new IndexResponse(new ShardId("idx", "uuid", 0), id, 1, 1, 1, true));
    }

    static BulkItemResponse failed(int position, String id, Exception cause) {
        return new BulkItemResponse(position, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure("idx", id, cause));
    }

    static BulkItemResponse rejected(int position, String id) {
        return failed(position, id, new OpenSearchRejectedExecutionException("rejected execution of coordinating operation"));
    }

    /** every item of the request succeeds */
    static BulkResponse allOk(BulkRequest request) {
        List<BulkItemResponse> items = new ArrayList<>();
        for (int i = 0; i < request.requests().size(); i++)
            items.add(ok(i, request.requests().get(i).id()));
        return new BulkResponse(items.toArray(new BulkItemResponse[0]), 1);
    }

    static RuntimeException rejection() {
        return new OpenSearchRejectedExecutionException("rejected_execution_exception: coordinating operation");
    }
}
