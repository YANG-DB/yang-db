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
import org.opensearch.transport.client.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.IntFunction;

/**
 * Sends index requests in bulks of at most {@link LoadSettings#maxRows()} rows / {@link LoadSettings#maxBytes()} bytes.
 * A rejected bulk (429, {@code rejected_execution_exception}) is retried with a doubling backoff; only the rejected items
 * of a partly accepted bulk are retried. A chunk that still fails is reported, and the next chunks are still sent: rows
 * already loaded are never failed.
 * <p>
 * With {@link LoadSettings#inFlight()} above 1 a load reads on while earlier bulks are on their way ({@link ParallelBulks}):
 * at most that many chunks are held, counting the one being filled. The rows are then stored and reported in the order the
 * bulks are answered, so when an id comes twice in one load, which of the two rows is stored isn't fixed.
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
    /** null: one bulk at a time, through {@link #sender} */
    private final Client client;

    /** sends with {@code client}, up to {@link LoadSettings#inFlight()} bulks at once */
    public ChunkedBulkLoader(LoadSettings settings, Client client) {
        this(settings, request -> client.bulk(request).actionGet(), Thread::sleep, settings.inFlight() > 1 ? client : null);
    }

    /** sends one bulk at a time */
    public ChunkedBulkLoader(LoadSettings settings, BulkSender sender) {
        this(settings, sender, Thread::sleep);
    }

    public ChunkedBulkLoader(LoadSettings settings, BulkSender sender, Sleeper sleeper) {
        this(settings, sender, sleeper, null);
    }

    private ChunkedBulkLoader(LoadSettings settings, BulkSender sender, Sleeper sleeper, Client client) {
        this.settings = settings;
        this.sender = sender;
        this.sleeper = sleeper;
        this.client = client;
    }

    /** sends {@code requests} in chunks: the same as adding them one by one to an {@link #open} load */
    public void send(List<IndexRequest> requests, Response upload) {
        Chunks chunks = open(upload);
        requests.forEach(chunks::add);
        chunks.close();
    }

    /** a load whose rows are added one by one: only the chunk being filled and those in flight are held */
    public Chunks open(Response upload) {
        return new Chunks(upload);
    }

    /**
     * Fills a chunk and sends it when the next row would pass {@link LoadSettings#maxRows()} or
     * {@link LoadSettings#maxBytes()}. The failure of a whole chunk names the total ("bulk 2 of 3"), which is known only
     * at {@link #close}, so those failures are added to the report then.
     */
    public final class Chunks {
        private final Response upload;
        /** by bulk number: several in flight are answered in any order, the report lists them in the order of the file */
        private final SortedMap<Integer, IntFunction<FuseError>> failedChunks = new TreeMap<>();
        private List<IndexRequest> current = new ArrayList<>();
        private long bytes;
        private int sent;
        /** null: each chunk is answered before {@link #add} returns */
        private final ParallelBulks bulks;

        private Chunks(Response upload) {
            this.upload = upload;
            this.bulks = client == null ? null : new ParallelBulks(settings.inFlight(), settings, client, answer -> { });
        }

        public void add(IndexRequest request) {
            long size = request.source() == null ? 0 : request.source().length();
            if (!current.isEmpty() && (current.size() >= settings.maxRows() || bytes + size > settings.maxBytes()))
                flush();
            current.add(request);
            bytes += size;
        }

        /** sends the last chunk, waits for the chunks in flight and reports those that failed */
        public void close() {
            if (!current.isEmpty())
                flush();
            if (bulks != null)
                orAbandon(bulks::finish);
            failedChunks.values().forEach(failure -> upload.failure(failure.apply(sent)));
        }

        private void flush() {
            List<IndexRequest> chunk = current;
            int number = ++sent;
            current = new ArrayList<>();
            bytes = 0;
            if (bulks == null) {
                sendChunk(chunk, number, sender, settings.retries(), upload, failedChunks);
            } else if (Thread.currentThread().isInterrupted()) {
                failedChunks.put(number, total -> new FuseError("commit failed", String.format("bulk %d of %d (%d rows) failed: not sent, the load was interrupted",
                        number, total, chunk.size())));
            } else {
                orAbandon(() -> bulks.send(bulk(chunk), (answer, retries) -> sendChunk(chunk, number, answer, retries, upload, failedChunks)));
            }
        }

        /** an interrupted wait: the bulks in flight are still counted, and {@link #flush} sends no other but reports its rows */
        private void orAbandon(Runnable wait) {
            try {
                wait.run();
            } catch (IllegalStateException e) {
                bulks.abandon();
            }
        }
    }

    private static BulkRequest bulk(List<IndexRequest> requests) {
        BulkRequest bulk = new BulkRequest();
        requests.forEach(bulk::add);
        return bulk;
    }

    private void sendChunk(List<IndexRequest> chunk, int number, BulkSender sender, int retries, Response upload,
                           SortedMap<Integer, IntFunction<FuseError>> failedChunks) {
        List<IndexRequest> pending = chunk;
        long wait = settings.backoffMs();
        for (int attempt = 0; ; attempt++) {
            List<IndexRequest> rejected = new ArrayList<>();
            try {
                BulkItemResponse[] items = sender.send(bulk(pending)).getItems();
                for (BulkItemResponse item : items) {
                    if (!item.isFailed()) {
                        upload.success(item.getId());
                    } else if (item.getFailure().getStatus() == RestStatus.TOO_MANY_REQUESTS && attempt < retries) {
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
                if (!isRejection(err) || attempt >= retries) {
                    int rows = pending.size();
                    failedChunks.put(number, total -> new FuseError("commit failed", String.format("bulk %d of %d (%d rows) failed: %s",
                            number, total, rows, err)));
                    logger.error("bulk {} failed: {}", number, err.toString());
                    return;
                }
            }
            logger.warn("bulk {} rejected, retry {} of {} in {} ms", number, attempt + 1, retries, wait);
            try {
                sleeper.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failedChunks.put(number, total -> new FuseError("commit failed", String.format("bulk %d of %d interrupted while waiting to retry", number, total)));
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
