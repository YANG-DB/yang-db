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

import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opensearch.ExceptionsHelper;
import org.opensearch.action.bulk.BulkItemResponse;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.core.rest.RestStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Sends index requests in bulks of at most {@link LoadSettings#maxRows()} rows / {@link LoadSettings#maxBytes()} bytes.
 * A rejected bulk (429, {@code rejected_execution_exception}) is retried with a doubling backoff; only the rejected items
 * of a partly accepted bulk are retried. A chunk that still fails is reported, and the next chunks are still sent: rows
 * already loaded are never failed.
 */
public class ChunkedBulkLoader {
    private static final Logger logger = LoggerFactory.getLogger(ChunkedBulkLoader.class);

    /** the transport: {@code client.bulk(request).actionGet()} in service, a fake in tests */
    public interface BulkSender {
        BulkResponse send(BulkRequest request) throws Exception;
    }

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final LoadSettings settings;
    private final BulkSender sender;
    private final Sleeper sleeper;

    public ChunkedBulkLoader(LoadSettings settings, BulkSender sender) {
        this(settings, sender, Thread::sleep);
    }

    public ChunkedBulkLoader(LoadSettings settings, BulkSender sender, Sleeper sleeper) {
        this.settings = settings;
        this.sender = sender;
        this.sleeper = sleeper;
    }

    /** the number of chunks {@code requests} is split into: the same split {@link #send} makes */
    public List<List<IndexRequest>> split(List<IndexRequest> requests) {
        List<List<IndexRequest>> chunks = new ArrayList<>();
        List<IndexRequest> current = new ArrayList<>();
        long bytes = 0;
        for (IndexRequest request : requests) {
            long size = request.source() == null ? 0 : request.source().length();
            if (!current.isEmpty() && (current.size() >= settings.maxRows() || bytes + size > settings.maxBytes())) {
                chunks.add(current);
                current = new ArrayList<>();
                bytes = 0;
            }
            current.add(request);
            bytes += size;
        }
        if (!current.isEmpty())
            chunks.add(current);
        return chunks;
    }

    public void send(List<IndexRequest> requests, Response upload) {
        List<List<IndexRequest>> chunks = split(requests);
        int number = 0;
        for (List<IndexRequest> chunk : chunks) {
            number++;
            sendChunk(chunk, number, chunks.size(), upload);
        }
    }

    private void sendChunk(List<IndexRequest> chunk, int number, int total, Response upload) {
        List<IndexRequest> pending = chunk;
        long wait = settings.backoffMs();
        for (int attempt = 0; ; attempt++) {
            List<IndexRequest> rejected = new ArrayList<>();
            try {
                BulkRequest bulk = new BulkRequest();
                pending.forEach(bulk::add);
                BulkItemResponse[] items = sender.send(bulk).getItems();
                for (BulkItemResponse item : items) {
                    if (!item.isFailed()) {
                        upload.success(item.getId());
                    } else if (item.getFailure().getStatus() == RestStatus.TOO_MANY_REQUESTS && attempt < settings.retries()) {
                        rejected.add(pending.get(item.getItemId()));
                    } else {
                        FuseError commitFailed = new FuseError("commit failed", item.getFailure().toString());
                        upload.failure(commitFailed);
                        logger.error(commitFailed.toString());
                    }
                }
                if (rejected.isEmpty())
                    return;
                pending = rejected;
            } catch (Exception err) {
                if (!isRejection(err) || attempt >= settings.retries()) {
                    upload.failure(new FuseError("commit failed", String.format("bulk %d of %d (%d rows) failed: %s",
                            number, total, pending.size(), err)));
                    logger.error("bulk {} of {} failed: {}", number, total, err.toString());
                    return;
                }
            }
            logger.warn("bulk {} of {} rejected, retry {} of {} in {} ms", number, total, attempt + 1, settings.retries(), wait);
            try {
                sleeper.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                upload.failure(new FuseError("commit failed", String.format("bulk %d of %d interrupted while waiting to retry", number, total)));
                return;
            }
            wait = Math.min(wait * 2, 30_000);
        }
    }

    static boolean isRejection(Throwable err) {
        for (Throwable t = err; t != null; t = t.getCause()) {
            if (ExceptionsHelper.status(t) == RestStatus.TOO_MANY_REQUESTS)
                return true;
            String text = String.valueOf(t.getMessage());
            if (text.contains("rejected_execution_exception"))
                return true;
            if (t.getCause() == t)
                break;
        }
        return false;
    }
}
