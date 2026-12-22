package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.ontology.schema.PartitionResolver;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.AssignmentCount;
import com.yangdb.fuse.model.results.LoadResponse;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.TimeSeriesIndexPartitions;
import javaslang.Tuple2;
import org.opensearch.action.DocWriteRequest;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.action.index.IndexRequestBuilder;
import org.opensearch.transport.client.Client;
import org.opensearch.common.xcontent.XContentType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.function.Consumer;

/**
 * documents bulk loading utilities
 */
public class LoadUtils {
    private static final Logger logger = LoggerFactory.getLogger(LoadUtils.class);

    private static final SimpleDateFormat sdf = new SimpleDateFormat(GlobalConstants.DEFAULT_DATE_FORMAT);
    private static ObjectMapper mapper = new ObjectMapper();

    static {
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    /**
     * INSERT must not overwrite: an existing id is reported as a failed item instead of being silently replaced.
     */
    public static IndexRequest.OpType opType(GraphDataLoader.Directive directive) {
        return directive == GraphDataLoader.Directive.UPSERT ? IndexRequest.OpType.INDEX : IndexRequest.OpType.CREATE;
    }

    public static Tuple2<Response, BulkRequestBuilder> load(PartitionResolver schema, Client client, DataTransformerContext<Object> context, IndexRequest.OpType opType) {
        Response upload = new Response("upload");
        BulkRequestBuilder bulk = client.prepareBulk();
        //populate bulk entities documents index requests
        for (DocumentBuilder documentBuilder : context.getEntities()) {
            try {
                if (documentBuilder.isSuccess())
                    buildIndexRequest(schema, client, bulk, documentBuilder, opType);
            } catch (FuseError.FuseErrorException e) {
                upload.failure(e.getError());
            }
        }
        //populate bulk relations document index requests
        for (DocumentBuilder e : context.getRelations()) {
            try {
                if (e.isSuccess())
                    buildIndexRequest(schema, client, bulk, e, opType);
            } catch (FuseError.FuseErrorException err) {
                upload.failure(err.getError());
            }
        }
        return new Tuple2<>(upload, bulk);
    }

    /**
     * Loads the context in chunks (KNOWN_ISSUES L5): the rows are sent in bulks of at most
     * {@link LoadSettings#maxRows()} rows / {@link LoadSettings#maxBytes()} bytes, a rejected bulk is retried with a
     * backoff, and a chunk that fails is reported without failing the rows of the other chunks. The loaded indices are in
     * the bulk-load profile (see {@link LoadProfile}) for the duration of the load.
     */
    public static Response loadChunked(PartitionResolver schema, Client client, DataTransformerContext<Object> context,
                                       IndexRequest.OpType opType, LoadSettings settings) {
        return loadChunked(schema, client, opType, settings, batches -> batches.accept(context));
    }

    /**
     * Loads documents that arrive in batches (a CSV read a few rows at a time): each batch is turned into index requests
     * and sent as above, so a load holds one batch and one chunk, not the whole file.
     *
     * @param source hands each batch to the consumer it is given, in order
     */
    public static Response loadChunked(PartitionResolver schema, Client client, IndexRequest.OpType opType, LoadSettings settings,
                                       Consumer<Consumer<DataTransformerContext<Object>>> source) {
        return loadChunked(schema, opType, new ChunkedBulkLoader(settings, request -> client.bulk(request).actionGet()),
                new LoadProfile(new ClientIndexOps(client), settings), source);
    }

    static Response loadChunked(PartitionResolver schema, IndexRequest.OpType opType, ChunkedBulkLoader loader, LoadProfile profile,
                                Consumer<Consumer<DataTransformerContext<Object>>> source) {
        Response upload = new Response("upload");
        LoadProfile.Session session = profile.open();
        ChunkedBulkLoader.Chunks chunks = loader.open(upload);
        boolean[] started = {false};
        try {
            source.accept(context -> {
                started[0] = true;
                for (List<DocumentBuilder> documents : Arrays.asList(context.getEntities(), context.getRelations())) {
                    for (DocumentBuilder document : documents) {
                        if (!document.isSuccess())
                            continue;
                        IndexRequest request;
                        try {
                            request = indexRequest(schema, document, opType);
                        } catch (FuseError.FuseErrorException e) {
                            upload.failure(e.getError());
                            continue;
                        }
                        session.enter(request.index());
                        chunks.add(request);
                    }
                }
            });
        } catch (RuntimeException e) {
            // nothing sent yet: the load failed as a whole, as before streaming
            if (!started[0])
                throw e;
            // rows already went out: send the rest and answer with what was stored and why the load stopped
            upload.failure(e instanceof FuseError.FuseErrorException ? ((FuseError.FuseErrorException) e).getError()
                    : new FuseError("load stopped", e.toString()));
        } finally {
            try {
                if (started[0])
                    chunks.close();
            } finally {
                session.close();
            }
        }
        return upload;
    }

    /** the same request {@link #buildIndexRequest} adds to a bulk, without a client */
    public static IndexRequest indexRequest(PartitionResolver schema, DocumentBuilder node, IndexRequest.OpType opType) {
        try {
            IndexRequest request = new IndexRequest(resolveIndex(schema, node).toLowerCase())
                    .id(node.getId())
                    .opType(opType)
                    .source(mapper.writeValueAsString(node.getNode()), XContentType.JSON);
            node.getRouting().ifPresent(request::routing);
            return request;
        } catch (Throwable err) {
            throw new FuseError.FuseErrorException("Error while building Index request", err,
                    new FuseError("Error while building Index request", err.getMessage()));
        }
    }

    public static IndexRequestBuilder buildIndexRequest(PartitionResolver schema, Client client, BulkRequestBuilder bulk, DocumentBuilder node, IndexRequest.OpType opType) {
        try {
            String index = resolveIndex(schema, node);
            IndexRequestBuilder request = client.prepareIndex()
                    .setIndex(index.toLowerCase())
                    .setId(node.getId())
                    .setOpType(opType)
                    .setSource(mapper.writeValueAsString(node.getNode()), XContentType.JSON);
            node.getRouting().ifPresent(request::setRouting);
            bulk.add(request);
            return request;
        } catch (Throwable err) {
            throw new FuseError.FuseErrorException("Error while building Index request", err,
                    new FuseError("Error while building Index request", err.getMessage()));
        }
    }

    /**
     * resolve index name according to schema and in case of range partitioned index - according to the partitioning field value
     *
     * @param node
     * @return
     */
    public static String resolveIndex(PartitionResolver schema, DocumentBuilder node) throws ParseException {
        String nodeType = node.getType();
        Optional<Tuple2<String, String>> field = node.getPartitionField();
        IndexPartitions partitions = schema.getPartition(nodeType);
        //todo validate the partitioned field is indeed the correct time field
        if (partitions instanceof TimeSeriesIndexPartitions) {
            // a time-partitioned document must land in the bucket covering its date - never in a fallback index
            if (!field.isPresent())
                throw partitionError(String.format("%s document %s has no value for its partition field", nodeType, node.getId()));
            String indexName = ((TimeSeriesIndexPartitions) partitions).getIndexName(parsePartitionDate(field.get()._2));
            if (indexName == null)
                throw partitionError(String.format("%s document %s: %s=%s is outside every partition bucket %s",
                        nodeType, node.getId(), field.get()._1, field.get()._2, partitions.getIndices()));
            return indexName;
        }
        return partitions.getPartitions().iterator().next().getIndices().iterator().next();
    }

    private static FuseError.FuseErrorException partitionError(String description) {
        // the message is set so callers that re-wrap the exception keep the description
        return new FuseError.FuseErrorException(description, new FuseError("Time partition error", description));
    }

    private static Date parsePartitionDate(String value) throws ParseException {
        synchronized (sdf) {
            return sdf.parse(value);
        }
    }

    /**
     * submit bulk request
     *
     * @param bulk
     * @param upload
     * @return
     */
    public static void submit(BulkRequestBuilder bulk, Response upload) {
        //bulk index data
        try {
            BulkResponse responses = bulk.get();
            final BulkItemResponse[] items = responses.getItems();
            for (BulkItemResponse item : items) {
                if (!item.isFailed()) {
                    upload.success(item.getId());
                } else {
                    //log error
                    BulkItemResponse.Failure failure = item.getFailure();
                    DocWriteRequest<?> request = bulk.request().requests().get(item.getItemId());
                    //todo - get additional information from request
                    FuseError commitFailed = new FuseError("commit failed", failure.toString());
                    upload.failure(commitFailed);
                    logger.error(commitFailed.toString());
                }
            }
        } catch (Exception err) {
            upload.failure(new FuseError("commit failed", err.toString()));
        }
    }

}
