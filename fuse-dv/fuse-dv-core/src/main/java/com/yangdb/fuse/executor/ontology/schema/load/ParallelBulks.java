package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.google.common.util.concurrent.Uninterruptibles;
import org.opensearch.action.DocWriteRequest;
import org.opensearch.action.bulk.BulkAction;
import org.opensearch.action.bulk.BulkRequest;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.bulk.BulkResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.transport.client.Client;
import org.opensearch.core.action.ActionListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Sends bulks without waiting for each answer. {@link #send} returns once fewer than {@code cap} bulks are in flight, so
 * at most {@code cap} are held, counting the one the caller builds next, and with a cap of 1 every bulk is answered
 * before the caller goes on.
 * <p>
 * It has no threads: the client sends asynchronously, and the answers are handled on the caller's thread, in the order
 * they arrive. A refused bulk is sent again there too, by {@link ChunkedBulkLoader}: its backoff also slows the caller.
 */
public class ParallelBulks {
    /** handles the answer of one bulk: the first send of {@code answer} returns it, the next ones go to the client */
    interface OnAnswer {
        void settle(ChunkedBulkLoader.BulkSender answer, int retries);
    }

    private final int cap;
    private final LoadSettings retry;
    private final Client client;
    private final Consumer<Response> onAnswer;
    private final BlockingQueue<Sent> answered = new LinkedBlockingQueue<>();
    private int inFlight;

    /**
     * @param retry    how often a refused bulk is sent again, and the first wait; a bulk is never split
     * @param onAnswer gets the {@link Response} given to {@link #send} once every row of that bulk is stored or failed
     */
    public ParallelBulks(int cap, LoadSettings retry, Client client, Consumer<Response> onAnswer) {
        this.cap = Math.max(1, cap);
        this.retry = retry;
        this.client = client;
        this.onAnswer = onAnswer;
    }

    /** sends the bulk, then handles the answers that are in and waits until fewer than {@code cap} bulks are in flight */
    public synchronized void send(BulkRequestBuilder bulk, Response response) {
        send(bulk.request(), (answer, retries) -> {
            LoadSettings oneBulk = new LoadSettings(Integer.MAX_VALUE, Long.MAX_VALUE, retries, retry.backoffMs(), false, false);
            List<IndexRequest> requests = new ArrayList<>();
            for (DocWriteRequest<?> request : bulk.request().requests()) {
                requests.add((IndexRequest) request);
            }
            new ChunkedBulkLoader(oneBulk, answer).send(requests, response);
            onAnswer.accept(response);
        });
    }

    /** as above, for a caller that counts the rows of the answer itself */
    synchronized void send(BulkRequest bulk, OnAnswer onAnswer) {
        Sent sent = new Sent(onAnswer);
        client.execute(BulkAction.INSTANCE, bulk, ActionListener.wrap(sent::answered, sent::failed));
        inFlight++;
        while (inFlight >= cap || !answered.isEmpty()) {
            settle(take(), retry.retries());
        }
    }

    /** waits for every bulk in flight */
    public synchronized void finish() {
        while (inFlight > 0) {
            settle(take(), retry.retries());
        }
    }

    /** after a failure: waits for every bulk in flight, also when interrupted, and sends none again */
    public synchronized void abandon() {
        while (inFlight > 0) {
            settle(Uninterruptibles.takeUninterruptibly(answered), 0);
        }
    }

    private Sent take() {
        try {
            return answered.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for a bulk", e);
        }
    }

    private void settle(Sent sent, int retries) {
        inFlight--;
        sent.onAnswer.settle(sent, retries);
    }

    /** a bulk on its way: to the loader that handles its answer, sending it the first time returns that answer */
    private final class Sent implements ChunkedBulkLoader.BulkSender {
        private final OnAnswer onAnswer;
        private BulkResponse answer;
        private Exception error;
        private boolean replayed;

        private Sent(OnAnswer onAnswer) {
            this.onAnswer = onAnswer;
        }

        private void answered(BulkResponse answer) {
            this.answer = answer;
            answered.add(this);
        }

        private void failed(Exception error) {
            this.error = error;
            answered.add(this);
        }

        @Override
        public BulkResponse send(BulkRequest again) throws Exception {
            if (replayed) {
                return client.bulk(again).actionGet();
            }
            replayed = true;
            if (error != null) {
                throw error;
            }
            return answer;
        }
    }
}
